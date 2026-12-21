package mlogcopilot.agent;

import mlogcopilot.llm.LlmTurn;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * Multi-turn persistent conversation state for a processor session.
 * Keeps prior {@link LlmTurn}s, compacted checkpoint summary, token telemetry, and code checkpoints
 * so follow-up prompts continue naturally without starting from scratch.
 */
public final class AgentSession{
    public static final int MAX_CHECKPOINTS = 10;

    public static final class Checkpoint{
        public final String label;
        public final String code;
        public final long createdAtMillis;

        public Checkpoint(String label, String code, long createdAtMillis){
            this.label = label == null ? "" : label;
            this.code = code == null ? "" : code;
            this.createdAtMillis = createdAtMillis;
        }
    }

    private final List<LlmTurn> history = new ArrayList<>();
    private final List<Checkpoint> checkpoints = new ArrayList<>();
    private String sessionId = newSessionId();
    private String compactedSummary = "";
    private String initialUserPrompt = "";
    private int turnCount;
    private int lastPromptTokens;
    private int lastCompletionTokens;
    private int lastCachedTokens;
    private int contextWindow;
    private int runGeneration;
    private volatile String liveDraft = "";

    public static String newSessionId(){
        return "ses_" + UUID.randomUUID().toString().replace("-", "");
    }

    public synchronized String sessionId(){
        return sessionId;
    }

    public synchronized boolean hasHistory(){
        return !history.isEmpty() || !compactedSummary.isEmpty() || turnCount > 0;
    }

    public synchronized int turnCount(){
        return turnCount;
    }

    public synchronized String initialUserPrompt(){
        return initialUserPrompt;
    }

    public synchronized String compactedSummary(){
        return compactedSummary;
    }

    public synchronized List<LlmTurn> copyHistory(){
        return new ArrayList<>(history);
    }

    public synchronized int lastPromptTokens(){ return lastPromptTokens; }
    public synchronized int lastCompletionTokens(){ return lastCompletionTokens; }
    public synchronized int lastCachedTokens(){ return lastCachedTokens; }
    public synchronized int contextWindow(){ return contextWindow; }

    public synchronized void recordUsage(int promptTokens, int completionTokens, int cachedTokens, int window){
        if(promptTokens > 0) this.lastPromptTokens = promptTokens;
        if(completionTokens > 0) this.lastCompletionTokens = completionTokens;
        if(cachedTokens >= 0) this.lastCachedTokens = cachedTokens;
        if(window > 0) this.contextWindow = window;
    }

    public synchronized int beginRun(){
        liveDraft = "";
        return ++runGeneration;
    }

    public synchronized void commit(String initialPrompt, String summary, List<LlmTurn> updatedHistory){
        commitIfCurrent(runGeneration, initialPrompt, summary, updatedHistory);
    }

    public synchronized boolean commitIfCurrent(int generation, String initialPrompt, String summary, List<LlmTurn> updatedHistory){
        if(generation != runGeneration) return false;
        if(this.initialUserPrompt.isEmpty() && initialPrompt != null && !initialPrompt.isEmpty()){
            this.initialUserPrompt = initialPrompt;
        }
        this.compactedSummary = summary == null ? "" : summary;
        this.history.clear();
        if(updatedHistory != null){
            this.history.addAll(updatedHistory);
        }
        this.turnCount++;
        return true;
    }

    public String liveDraft(){
        return liveDraft;
    }

    public void setLiveDraft(String code){
        if(code != null && !code.trim().isEmpty()) this.liveDraft = code;
    }

    public synchronized void addCheckpoint(String label, String code){
        setLiveDraft(code);
        if(code == null || code.trim().isEmpty()) return;
        if(!checkpoints.isEmpty() && checkpoints.get(checkpoints.size() - 1).code.equals(code)) return;
        checkpoints.add(new Checkpoint(label, code, System.currentTimeMillis()));
        while(checkpoints.size() > MAX_CHECKPOINTS){
            checkpoints.remove(0);
        }
    }

    public synchronized List<Checkpoint> checkpoints(){
        return Collections.unmodifiableList(new ArrayList<>(checkpoints));
    }

    public synchronized void reset(){
        sessionId = newSessionId();
        history.clear();
        compactedSummary = "";
        initialUserPrompt = "";
        turnCount = 0;
        lastPromptTokens = 0;
        lastCompletionTokens = 0;
        lastCachedTokens = 0;
        contextWindow = 0;
        checkpoints.clear();
        liveDraft = "";
        runGeneration++;
    }
}
