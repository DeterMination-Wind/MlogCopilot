package mlogcopilot.agent;

import mlogcopilot.llm.LlmEvent;
import mlogcopilot.llm.LlmTurn;
import mlogcopilot.llm.ModelLimits;
import mlogcopilot.util.TextUtil;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * KV-cache-friendly context compaction aligned with DeepSeek Harness (DSH):
 * <ul>
 *   <li><b>Append-only until high watermark:</b> Older turns are never mutated in-place during normal growth,
 *       keeping the prompt prefix byte-identical so provider KV/prompt caching stays warm.</li>
 *   <li><b>Dynamic model context-window metering:</b> Trigger threshold scales with the model's real
 *       {@code contextWindow} ({@code contextWindow - reserveTokens}), combining provider-reported prompt
 *       tokens with a conservative local estimator.</li>
 *   <li><b>Dual trigger paths:</b> {@code pre-step} pressure compaction at high watermark, plus
 *       {@code request-error} overflow recovery (normal &amp; aggressive) when a provider rejects a request
 *       for context length.</li>
 *   <li><b>Balanced single-transaction fold:</b> Folds an older prefix of complete {@link LlmTurn}s
 *       (preserving {@code tool_call}/{@code tool_result} pairing) into one stable checkpoint summary.</li>
 * </ul>
 */
final class ContextCompactor{
    static final int DEFAULT_RESERVE_TOKENS = 16_384;
    static final int KEEP_RECENT_TOKENS_CAP = 24_000;
    private static final int MAX_SUMMARY_CHARS = 16_000;
    private static final int OVERFLOW_PRUNE_HEAD = 600;
    private static final int OVERFLOW_PRUNE_TAIL = 240;
    private static final int AGGRESSIVE_TEXT_LIMIT = 1_600;

    interface Summarizer{
        String summarize(String prompt) throws Exception;
    }

    static final class Result{
        final boolean compacted;
        final int tokensBefore;
        final int tokensAfter;
        final int foldedTurns;
        final String summary;

        Result(boolean compacted, int tokensBefore, int tokensAfter, int foldedTurns, String summary){
            this.compacted = compacted;
            this.tokensBefore = tokensBefore;
            this.tokensAfter = tokensAfter;
            this.foldedTurns = foldedTurns;
            this.summary = summary == null ? "" : summary;
        }
    }

    private ContextCompactor(){
    }

    /** Computes the pre-step compaction trigger in tokens: {@code contextWindow - reserveTokens}. */
    static int triggerTokens(int contextWindow, int maxOutputTokens){
        int ctx = Math.max(ModelLimits.MIN_CONTEXT_WINDOW, contextWindow);
        int desiredReserve = maxOutputTokens > 0 ? maxOutputTokens : DEFAULT_RESERVE_TOKENS;
        int minReserve = Math.min(DEFAULT_RESERVE_TOKENS, ctx / 4);
        int maxReserve = ctx / 3;
        int reserve = Math.max(minReserve, Math.min(desiredReserve, ctx / 4));
        reserve = Math.min(reserve, maxReserve);
        return Math.max(ctx / 2, ctx - reserve);
    }

    /** Estimates tokens for mixed ASCII/code/CJK text without allocating temporary buffers. */
    static int estimateTokens(String text){
        if(text == null || text.isEmpty()) return 0;
        int nonAscii = 0;
        int len = text.length();
        for(int i = 0; i < len; i++){
            if(text.charAt(i) > 0x7F) nonAscii++;
        }
        int ascii = len - nonAscii;
        // Conservative estimate: ~3.5 ASCII chars/token, ~1.4 CJK/non-ASCII chars/token.
        return (ascii * 2 + 6) / 7 + (nonAscii * 5 + 6) / 7;
    }

    static int estimateTurnTokens(LlmTurn turn){
        if(turn == null) return 0;
        int total = 12 + estimateTokens(turn.text);
        for(int i = 0; i < turn.calls.size(); i++){
            LlmEvent call = turn.calls.get(i);
            total += 16 + estimateTokens(call.name) + estimateTokens(call.arguments)
                + estimateTokens(turn.outputs.get(i)) + (call.continuationLength() / 4);
        }
        return total;
    }

    static int estimateContextTokens(String systemPrompt, String userPrompt, String compactedSummary, List<LlmTurn> history){
        int total = 32 + estimateTokens(systemPrompt) + estimateTokens(userPrompt) + estimateTokens(compactedSummary);
        if(history != null){
            for(LlmTurn turn : history){
                total += estimateTurnTokens(turn);
            }
        }
        return total;
    }

    /**
     * Pre-step pressure compaction: returns immediately with zero mutation when below
     * {@link #triggerTokens(int, int)}, preserving KV cache across normal turns.
     */
    static Result compactIfNeeded(
        String systemPrompt,
        String userPrompt,
        String existingSummary,
        List<LlmTurn> history,
        int contextWindow,
        int maxOutputTokens,
        Summarizer summarizer
    ){
        return compactIfNeeded(systemPrompt, userPrompt, existingSummary, history, contextWindow, maxOutputTokens, 0, summarizer);
    }

    static Result compactIfNeeded(
        String systemPrompt,
        String userPrompt,
        String existingSummary,
        List<LlmTurn> history,
        int contextWindow,
        int maxOutputTokens,
        int reportedPromptTokens,
        Summarizer summarizer
    ){
        int estimated = estimateContextTokens(systemPrompt, userPrompt, existingSummary, history);
        int before = Math.max(estimated, Math.max(0, reportedPromptTokens));
        int trigger = triggerTokens(contextWindow, maxOutputTokens);
        if(before < trigger || history == null || history.size() <= 1){
            return new Result(false, before, before, 0, existingSummary);
        }
        return foldOlderTurns(systemPrompt, userPrompt, existingSummary, history, contextWindow, false, false, before, summarizer);
    }

    /**
     * Provider-confirmed overflow recovery ({@code request-error}): forces a balanced fold
     * even if the heuristic token estimate was below {@link #triggerTokens(int, int)}.
     */
    static Result compactForOverflow(
        String systemPrompt,
        String userPrompt,
        String existingSummary,
        List<LlmTurn> history,
        int contextWindow,
        Summarizer summarizer
    ){
        return compactForOverflow(systemPrompt, userPrompt, existingSummary, history, contextWindow, false, summarizer);
    }

    static Result compactForOverflow(
        String systemPrompt,
        String userPrompt,
        String existingSummary,
        List<LlmTurn> history,
        int contextWindow,
        boolean aggressive,
        Summarizer summarizer
    ){
        int before = estimateContextTokens(systemPrompt, userPrompt, existingSummary, history);
        if(history == null || history.isEmpty()){
            return new Result(false, before, before, 0, existingSummary);
        }
        return foldOlderTurns(systemPrompt, userPrompt, existingSummary, history, contextWindow, true, aggressive, before, summarizer);
    }

    private static Result foldOlderTurns(
        String systemPrompt,
        String userPrompt,
        String existingSummary,
        List<LlmTurn> history,
        int contextWindow,
        boolean overflow,
        boolean aggressive,
        int before,
        Summarizer summarizer
    ){
        int ctx = Math.max(ModelLimits.MIN_CONTEXT_WINDOW, contextWindow);
        int keepBudget = overflow
            ? (aggressive ? Math.min(3_000, ctx / 16) : Math.min(8_000, ctx / 10))
            : Math.min(KEEP_RECENT_TOKENS_CAP, ctx / 5);

        int cut = chooseFoldCut(history, keepBudget, overflow);
        if(cut <= 0 && !aggressive){
            return new Result(false, before, before, 0, existingSummary);
        }

        String nextSummary = existingSummary == null ? "" : existingSummary;
        if(cut > 0){
            List<LlmTurn> folded = new ArrayList<>(history.subList(0, cut));
            String transcript = buildTranscriptForSummary(existingSummary, folded);
            String summarized = null;
            if(summarizer != null){
                try{
                    String raw = summarizer.summarize(transcript);
                    if(raw != null && !raw.trim().isEmpty()){
                        summarized = TextUtil.limit(raw.trim(), MAX_SUMMARY_CHARS);
                    }
                }catch(java.util.concurrent.CancellationException cancelled){
                    throw cancelled;
                }catch(Exception ignored){
                }
            }
            if(summarized == null || summarized.isEmpty()){
                summarized = buildDeterministicSummary(existingSummary, folded);
            }
            nextSummary = summarized;
            history.subList(0, cut).clear();
        }

        boolean pruned = false;
        // On provider-confirmed overflow, prune massive remaining tool outputs (and huge turn.text on aggressive pass).
        if(overflow && !history.isEmpty()){
            pruned = pruneHugeOutputsIdempotently(history, OVERFLOW_PRUNE_HEAD, OVERFLOW_PRUNE_TAIL, aggressive);
        }

        int after = estimateContextTokens(systemPrompt, userPrompt, nextSummary, history);
        boolean didWork = cut > 0 || pruned;
        return new Result(didWork, before, after, cut, nextSummary);
    }

    /**
     * Picks the number of leading {@link LlmTurn}s to fold so the suffix fits within {@code keepBudget}.
     * Always cuts between complete {@link LlmTurn}s, keeping tool_call / tool_result pairs strictly balanced.
     */
    private static int chooseFoldCut(List<LlmTurn> history, int keepBudget, boolean overflow){
        int size = history.size();
        if(size == 0) return 0;
        if(size == 1) return overflow ? 1 : 0;

        int keptTokens = 0;
        int keepCount = 0;
        for(int i = size - 1; i >= 1; i--){
            int t = estimateTurnTokens(history.get(i));
            if(keepCount == 0 || keptTokens + t <= keepBudget){
                keptTokens += t;
                keepCount++;
            }else{
                break;
            }
        }
        int cut = size - keepCount;
        // On overflow, guarantee at least half of older turns (minimum 1) are folded.
        if(overflow && cut == 0) cut = Math.max(1, size / 2);
        return cut;
    }

    /** Idempotent head + marker + tail pruning, used only during overflow compaction. */
    private static boolean pruneHugeOutputsIdempotently(List<LlmTurn> history, int headLen, int tailLen, boolean pruneAssistantText){
        int minTrigger = headLen + tailLen + 96;
        boolean anyChanged = false;
        for(int i = 0; i < history.size(); i++){
            LlmTurn turn = history.get(i);
            boolean changed = false;
            String nextText = turn.text;
            if(pruneAssistantText && nextText != null && nextText.length() > AGGRESSIVE_TEXT_LIMIT){
                int omitted = nextText.length() - AGGRESSIVE_TEXT_LIMIT;
                nextText = nextText.substring(0, AGGRESSIVE_TEXT_LIMIT / 2)
                    + "\n...[assistant text compacted on overflow: " + omitted + " chars omitted]...\n"
                    + nextText.substring(nextText.length() - AGGRESSIVE_TEXT_LIMIT / 2);
                changed = true;
            }
            List<String> nextOutputs = new ArrayList<>(turn.outputs.size());
            for(int j = 0; j < turn.outputs.size(); j++){
                String out = turn.outputs.get(j);
                if(out.length() > minTrigger){
                    int omitted = out.length() - headLen - tailLen;
                    String pruned = out.substring(0, headLen)
                        + "\n...[compacted on overflow: " + omitted + " chars omitted]...\n"
                        + out.substring(out.length() - tailLen);
                    if(pruned.length() < out.length()){
                        nextOutputs.add(pruned);
                        changed = true;
                        continue;
                    }
                }
                nextOutputs.add(out);
            }
            if(changed){
                history.set(i, new LlmTurn(nextText, turn.calls, nextOutputs));
                anyChanged = true;
            }
        }
        return anyChanged;
    }

    /** Detects provider-confirmed context/token-limit errors for DSH request-error recovery. */
    static boolean isContextOverflowError(Throwable error){
        for(Throwable cur = error; cur != null; cur = cur.getCause()){
            String msg = cur.getMessage();
            if(msg == null || msg.isEmpty()) continue;
            String lower = msg.toLowerCase(Locale.ROOT);
            if(lower.contains("maximum context length")
                || lower.contains("context_length_exceeded")
                || lower.contains("context length exceeded")
                || lower.contains("context window")
                || lower.contains("prompt is too long")
                || lower.contains("input is too long")
                || lower.contains("too many tokens")
                || lower.contains("exceeds the maximum number of tokens")
                || lower.contains("token limit")
                || lower.contains("reduce the length of the messages")
                || lower.contains("max_prompt_tokens")
                || lower.contains("context_window_exceeded")
                || lower.contains("num_ctx")
                || lower.contains("string too long")
                || (lower.contains("request too large") && (lower.contains("token") || lower.contains("413") || lower.contains("400")))){
                return true;
            }
        }
        return false;
    }

    private static String buildTranscriptForSummary(String existingSummary, List<LlmTurn> folded){
        StringBuilder sb = new StringBuilder();
        sb.append("Create a concise, factual compaction checkpoint (max 2000 chars) of the earlier MlogCopilot session. ")
          .append("Preserve: (1) verified processor links/buildings/coordinates, (2) exact Mlog/LogicSugar syntax & pitfalls learned, ")
          .append("(3) current design plan and decisions, (4) errors already encountered so they are not repeated. Omit raw JSON dumps.\n\n");
        if(existingSummary != null && !existingSummary.isEmpty()){
            sb.append("PREVIOUS CHECKPOINT:\n").append(TextUtil.limit(existingSummary, 4000)).append("\n\n");
        }
        sb.append("TURNS TO FOLD:\n");
        for(int i = 0; i < folded.size(); i++){
            LlmTurn turn = folded.get(i);
            sb.append("--- Turn ").append(i + 1).append(" ---\n");
            if(!turn.text.isEmpty()) sb.append("Assistant: ").append(TextUtil.limit(turn.text, 500)).append('\n');
            for(int j = 0; j < turn.calls.size(); j++){
                LlmEvent call = turn.calls.get(j);
                sb.append("Tool ").append(call.name).append('(').append(TextUtil.limit(call.arguments, 200)).append(") -> ")
                  .append(TextUtil.limit(turn.outputs.get(j).replace('\n', ' '), 400)).append('\n');
            }
        }
        return TextUtil.limit(sb.toString(), 32_000);
    }

    static String buildDeterministicSummary(String existingSummary, List<LlmTurn> folded){
        StringBuilder sb = new StringBuilder();
        if(existingSummary != null && !existingSummary.isEmpty()){
            sb.append(TextUtil.limit(existingSummary, 4000)).append("\n");
        }
        sb.append("Checkpoint of ").append(folded.size()).append(" earlier tool turn(s):\n");
        for(LlmTurn turn : folded){
            for(int j = 0; j < turn.calls.size(); j++){
                LlmEvent call = turn.calls.get(j);
                sb.append("- ").append(call.name).append('(').append(TextUtil.limit(call.arguments, 140)).append("): ")
                  .append(TextUtil.limit(turn.outputs.get(j).replace('\n', ' '), 240)).append('\n');
            }
        }
        return TextUtil.limit(sb.toString(), MAX_SUMMARY_CHARS);
    }
}
