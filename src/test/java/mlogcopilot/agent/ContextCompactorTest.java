package mlogcopilot.agent;

import mlogcopilot.llm.LlmEvent;
import mlogcopilot.llm.LlmEventListener;
import mlogcopilot.llm.LlmProvider;
import mlogcopilot.llm.LlmRequest;
import mlogcopilot.llm.LlmTurn;
import mlogcopilot.llm.ProviderCapabilities;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

final class ContextCompactorTest{
    @Test
    void staysStrictlyAppendOnlyBelowHighWatermarkToPreserveKvCache(){
        List<LlmTurn> history = new ArrayList<>();
        // 5 turns * 30,000 ASCII chars = 150,000 chars (~43K tokens) — well below 128K and 1M windows.
        String payload = repeat('A', 30_000);
        for(int i = 0; i < 5; i++){
            LlmEvent call = LlmEvent.toolCall("call_" + i, "read_knowledge_entry", "{\"pack\":\"mindcode-tips\"}");
            history.add(new LlmTurn("thinking " + i, Collections.singletonList(call), Collections.singletonList(payload)));
        }

        // Neither a 128K model nor a 1M model should mutate older turns at 150K chars.
        ContextCompactor.Result res128k = ContextCompactor.compactIfNeeded("sys", "usr", "", history, 128_000, 0, null);
        assertFalse(res128k.compacted);
        assertEquals(5, history.size());
        assertEquals(payload, history.get(0).outputs.get(0));

        ContextCompactor.Result res1m = ContextCompactor.compactIfNeeded("sys", "usr", "", history, 1_000_000, 65_536, null);
        assertFalse(res1m.compacted);
        assertEquals(5, history.size());
        assertEquals(payload, history.get(0).outputs.get(0));
    }

    @Test
    void foldsOlderBalancedTurnsOnceAtDynamicHighWatermark(){
        List<LlmTurn> history = new ArrayList<>();
        // 5 turns * 100,000 ASCII chars = 500,000 chars (~143K tokens) -> exceeds 128K trigger (~111K),
        // but still well below a 1M context window trigger (~934K).
        String huge = repeat('B', 100_000);
        for(int i = 0; i < 5; i++){
            LlmEvent call = LlmEvent.toolCall("call_" + i, "search_knowledge", "{\"query\":\"unit\"}");
            history.add(new LlmTurn("step " + i, Collections.singletonList(call), Collections.singletonList(huge)));
        }

        // 1M model must NOT compact at ~143K tokens
        ContextCompactor.Result res1m = ContextCompactor.compactIfNeeded("sys", "usr", "", history, 1_000_000, 65_536, null);
        assertFalse(res1m.compacted);
        assertEquals(5, history.size());

        // 128K model DOES fold older turns into one checkpoint while keeping the newest turn intact
        ContextCompactor.Result res128k = ContextCompactor.compactIfNeeded(
            "sys", "usr", "", history, 128_000, 0,
            prompt -> "- Goal: heal damaged buildings\n- Verified links: vault1"
        );
        assertTrue(res128k.compacted);
        assertEquals(4, res128k.foldedTurns);
        assertEquals(1, history.size());
        assertEquals(huge, history.get(0).outputs.get(0));
        assertTrue(res128k.summary.contains("heal damaged buildings"));
        assertTrue(res128k.tokensAfter < res128k.tokensBefore);
    }

    @Test
    void detectsProviderOverflowErrorsAndRecoversViaRunnerRetry() throws Exception{
        assertTrue(ContextCompactor.isContextOverflowError(new IllegalStateException("HTTP 400: This model's maximum context length is 128000 tokens")));
        assertTrue(ContextCompactor.isContextOverflowError(new IllegalStateException("context_length_exceeded")));
        assertTrue(ContextCompactor.isContextOverflowError(new IllegalStateException("prompt is too long: 210000 tokens > 200000 maximum")));
        assertFalse(ContextCompactor.isContextOverflowError(new IllegalStateException("HTTP 401: Invalid API key")));

        AtomicInteger step = new AtomicInteger();
        LlmProvider mock = new LlmProvider(){
            @Override public ProviderCapabilities capabilities(){ return ProviderCapabilities.compatible(); }
            @Override public void stream(LlmRequest req, LlmEventListener listener){
                int callNo = step.incrementAndGet();
                if(callNo == 1){
                    listener.onEvent(LlmEvent.toolCall("tc_1", "get_mlog_reference", "{\"query\":\"ubind\"}"));
                }else if(callNo == 2){
                    // Simulate provider rejecting with context overflow on step 2
                    throw new IllegalStateException("HTTP 400: maximum context length exceeded");
                }else if(callNo == 3){
                    // Compaction summarizer call
                    listener.onEvent(LlmEvent.text("- Checked ubind reference"));
                }else{
                    // Retried step 2 after overflow compaction must carry the checkpoint summary
                    assertTrue(req.compactedSummary.contains("Checked ubind reference"));
                    assertTrue(req.history.isEmpty());
                    listener.onEvent(LlmEvent.text("```mlog\nubind @poly\nend\n```"));
                }
            }
        };

        AgentRunner runner = new AgentRunner();
        BlockingQueue<AgentResult> results = new LinkedBlockingQueue<>();
        try{
            AgentRequest request = AgentRequest.builder()
                .task(AgentTask.GENERATE)
                .prompt("bind poly")
                .model("deepseek-reasoner")
                .provider(mock)
                .preferLogicSugar(false)
                .enabledKnowledgePacks(Collections.<String>emptySet())
                .build();
            runner.start(request, null, results::add);
            AgentResult result = results.poll(6, TimeUnit.SECONDS);
            assertNotNull(result, "Workflow did not complete");
            assertTrue(result.success, "Expected recovery after overflow error, got: " + result.error);
            assertTrue(result.code.contains("ubind @poly"));
            assertEquals(4, step.get());
        }finally{
            runner.shutdown();
        }
    }

    private static String repeat(char c, int count){
        StringBuilder sb = new StringBuilder(count);
        for(int i = 0; i < count; i++) sb.append(c);
        return sb.toString();
    }
}
