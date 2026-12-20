package mlogcopilot.agent;

import arc.util.serialization.JsonValue;
import mlogcopilot.game.GameSnapshot;
import mlogcopilot.llm.*;
import mlogcopilot.mlog.MlogSimulator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class AgentUpgradeTest{
    private final AgentRunner runner = new AgentRunner();

    @AfterEach
    void tearDown(){
        runner.shutdown();
    }

    @Test
    void simulatorExecutesMlogWithMockVarsAndStepCap(){
        Map<String, Object> mocks = new LinkedHashMap<>();
        mocks.put("x", 6.0);
        mocks.put("y", 7.0);
        String code = "op mul z x y\nprint \"ans=\"\nprint z\nend";
        JsonValue res = MlogSimulator.simulate(code, false, 4, mocks);
        assertTrue(res.getBoolean("ok"), JsonSupport.json(res));
        assertEquals("ans=42", res.getString("printBuffer"));
        assertTrue(res.getInt("stepsRun") > 0 && res.getInt("stepsRun") <= 10);
        assertEquals(42.0, res.get("vars").getDouble("z"), 0.001);
    }

    @Test
    void draftToolsAllowSurgicalEditAndFallbackToDraftBuffer() throws Exception{
        AtomicInteger turn = new AtomicInteger();
        BlockingQueue<AgentResult> results = new LinkedBlockingQueue<>();
        runner.start(AgentRequest.builder()
            .task(AgentTask.MODIFY_SELECTION)
            .currentCode("set a 1\nset b 2\nend")
            .prompt("Change b to 99")
            .limits(new AgentLimits(6, 1, 5000))
            .provider(new StubProvider(){
                @Override
                public void stream(LlmRequest request, LlmEventListener listener){
                    int n = turn.incrementAndGet();
                    if(n == 1){
                        listener.onEvent(LlmEvent.toolCall("c1", "edit_draft",
                            "{\"startLine\":2,\"endLine\":2,\"replacement\":\"set b 99\"}"));
                    }else{
                        // Return prose without a code fence; AgentRunner should fall back to modified DraftBuffer.
                        listener.onEvent(LlmEvent.text("Updated line 2 in the working draft."));
                    }
                }
            }).build(), null, results::add);

        AgentResult res = results.poll(5, TimeUnit.SECONDS);
        assertNotNull(res);
        assertTrue(res.success, res.error);
        assertEquals("set a 1\nset b 99\nend", res.code);
    }

    @Test
    void multiTurnAgentSessionPreservesHistoryAcrossRuns() throws Exception{
        AgentSession session = new AgentSession();
        List<LlmRequest> seen = new ArrayList<>();
        BlockingQueue<AgentResult> results = new LinkedBlockingQueue<>();

        runner.start(AgentRequest.builder()
            .prompt("Write counter")
            .session(session)
            .provider(new StubProvider(){
                @Override
                public void stream(LlmRequest request, LlmEventListener listener){
                    seen.add(request);
                    listener.onEvent(LlmEvent.usage(1200, 150, 400, 1350));
                    listener.onEvent(LlmEvent.text("```mlog\nset c 1\nend\n```"));
                }
            }).build(), null, results::add);

        AgentResult r1 = results.poll(5, TimeUnit.SECONDS);
        assertNotNull(r1);
        assertTrue(r1.success, r1.error);
        assertTrue(session.hasHistory());
        assertEquals(1, session.turnCount());
        assertEquals(1200, session.lastPromptTokens());
        assertEquals(400, session.lastCachedTokens());
        assertEquals(1, session.checkpoints().size());

        runner.start(AgentRequest.builder()
            .prompt("Increment c by 2")
            .currentCode(r1.code)
            .session(session)
            .provider(new StubProvider(){
                @Override
                public void stream(LlmRequest request, LlmEventListener listener){
                    seen.add(request);
                    listener.onEvent(LlmEvent.text("```mlog\nset c 3\nend\n```"));
                }
            }).build(), null, results::add);

        AgentResult r2 = results.poll(5, TimeUnit.SECONDS);
        assertNotNull(r2);
        assertTrue(r2.success, r2.error);
        assertEquals(2, session.turnCount());
        assertFalse(seen.get(1).history.isEmpty(), "Second run should carry prior session history");
        assertTrue(seen.get(1).followUp.contains("Increment c by 2"));
    }

    @Test
    void steeringInjectsFollowUpMidRun() throws Exception{
        AtomicInteger round = new AtomicInteger();
        List<LlmRequest> seen = new ArrayList<>();
        BlockingQueue<AgentResult> results = new LinkedBlockingQueue<>();
        CountDownLatch inFirstRound = new CountDownLatch(1);
        CountDownLatch allowProceed = new CountDownLatch(1);

        AgentHandle handle = runner.start(AgentRequest.builder()
            .prompt("Build display")
            .limits(new AgentLimits(4, 1, 5000))
            .provider(new StubProvider(){
                @Override
                public void stream(LlmRequest request, LlmEventListener listener) throws Exception{
                    seen.add(request);
                    int n = round.incrementAndGet();
                    if(n == 1){
                        inFirstRound.countDown();
                        allowProceed.await(3, TimeUnit.SECONDS);
                        listener.onEvent(LlmEvent.text("```mlog\nset a 1\nend\n```"));
                    }else{
                        listener.onEvent(LlmEvent.text("```mlog\nset a 2\nend\n```"));
                    }
                }
            }).build(), null, results::add);

        assertTrue(inFirstRound.await(3, TimeUnit.SECONDS));
        assertTrue(handle.steer("Actually set a to 2"));
        allowProceed.countDown();

        AgentResult res = results.poll(5, TimeUnit.SECONDS);
        assertNotNull(res);
        assertTrue(res.success, res.error);
        assertEquals("set a 2\nend", res.code);
        assertEquals(2, seen.size());
        assertTrue(seen.get(1).followUp.contains("Actually set a to 2"));
    }

    @Test
    void doomLoopBreaksAfterThreeIdenticalCalls() throws Exception{
        AtomicInteger round = new AtomicInteger();
        List<LlmRequest> seen = new ArrayList<>();
        BlockingQueue<AgentResult> results = new LinkedBlockingQueue<>();

        runner.start(AgentRequest.builder()
            .prompt("Loop test")
            .limits(new AgentLimits(6, 1, 5000))
            .provider(new StubProvider(){
                @Override
                public void stream(LlmRequest request, LlmEventListener listener){
                    seen.add(request);
                    int n = round.incrementAndGet();
                    if(n <= 3){
                        listener.onEvent(LlmEvent.toolCall("c" + n, "validate_draft", "{}"));
                    }else{
                        listener.onEvent(LlmEvent.text("```mlog\nend\n```"));
                    }
                }
            }).build(), null, results::add);

        AgentResult res = results.poll(5, TimeUnit.SECONDS);
        assertNotNull(res);
        assertTrue(res.success, res.error);
        assertEquals(4, seen.size());
        assertTrue(seen.get(3).followUp.contains("3 times"));
    }

    @Test
    void openAiJsonMergesAdjacentUserMessagesAndIncludesUsageOption(){
        LlmRequest req = LlmRequest.builder()
            .model("gpt-5.4")
            .userPrompt("Primary request")
            .compactedSummary("Earlier summary")
            .followUp("Extra steering")
            .streaming(true)
            .build();
        JsonValue body = JsonSupport.parse(OpenAIJson.chatRequest(req, ProviderCapabilities.compatible(), true));
        assertTrue(body.get("stream_options").getBoolean("include_usage"));
        JsonValue messages = body.get("messages");
        // All three user texts must merge into ONE user message (no consecutive role:"user")
        int userCount = 0;
        for(JsonValue msg : messages){
            if("user".equals(msg.getString("role"))) userCount++;
        }
        assertEquals(1, userCount);
        String merged = messages.get(messages.size - 1).getString("content");
        assertTrue(merged.contains("Primary request"));
        assertTrue(merged.contains("Earlier summary"));
        assertTrue(merged.contains("Extra steering"));
    }


    @Test
    void openCodeGoProfileAndStableSessionHeaderAcrossTurns() throws Exception{
        mlogcopilot.ui.ProviderProfiles.Profile profile = mlogcopilot.ui.ProviderProfiles.find("opencode-go");
        assertNotNull(profile);
        assertEquals("https://opencode.ai/zen/go/v1/chat/completions", profile.endpoint);
        assertEquals("deepseek-v4.1-flash", profile.model);
        assertTrue(SseHttpClient.isOpenCodeEndpoint("https://opencode.ai/zen/go/v1/chat/completions"));
        assertTrue(SseHttpClient.isOpenCodeEndpoint("https://opencode.ai/inference/go/v1/responses"));
        assertFalse(SseHttpClient.isOpenCodeEndpoint("https://api.openai.com/v1/responses"));
        assertFalse(SseHttpClient.isOpenCodeEndpoint("https://evil-opencode.ai/v1/chat/completions"));

        AgentSession session = new AgentSession();
        String sid1 = session.sessionId();
        assertTrue(sid1.startsWith("ses_") && sid1.length() == 36);

        List<LlmRequest> seen = new ArrayList<>();
        BlockingQueue<AgentResult> results = new LinkedBlockingQueue<>();
        for(int i = 0; i < 2; i++){
            runner.start(AgentRequest.builder()
                .endpoint("https://opencode.ai/zen/go/v1/chat/completions")
                .model("deepseek-v4.1-flash")
                .prompt("Turn " + (i + 1))
                .session(session)
                .provider(new StubProvider(){
                    @Override
                    public void stream(LlmRequest request, LlmEventListener listener){
                        seen.add(request);
                        listener.onEvent(LlmEvent.text("```mlog\nend\n```"));
                    }
                }).build(), null, results::add);
            AgentResult res = results.poll(5, TimeUnit.SECONDS);
            assertNotNull(res);
            assertTrue(res.success, res.error);
        }
        assertEquals(2, seen.size());
        assertEquals(sid1, seen.get(0).headers.get("x-opencode-session"));
        assertEquals(sid1, seen.get(1).headers.get("x-opencode-session"));

        session.reset();
        String sid2 = session.sessionId();
        assertTrue(sid2.startsWith("ses_") && sid2.length() == 36);
        assertNotEquals(sid1, sid2);
    }

    private abstract static class StubProvider implements LlmProvider{
        @Override
        public ProviderCapabilities capabilities(){
            return ProviderCapabilities.compatible();
        }
    }

    @Test
    void midRunFailurePreservesSessionHistoryAndDraftForFollowUp() throws Exception{
        AgentSession session = new AgentSession();
        AtomicInteger calls = new AtomicInteger();
        BlockingQueue<AgentResult> results = new LinkedBlockingQueue<>();
        runner.start(AgentRequest.builder()
            .prompt("Write a counter")
            .session(session)
            .provider(new StubProvider(){
                @Override
                public void stream(LlmRequest request, LlmEventListener listener) throws Exception{
                    int n = calls.incrementAndGet();
                    if(n == 1){
                        listener.onEvent(LlmEvent.toolCall("tc_1", "set_draft", "{\"code\":\"set x 1\\nend\"}"));
                        listener.onEvent(LlmEvent.done());
                    }else{
                        throw new java.io.IOException("Simulated transient disconnect");
                    }
                }
            }).build(), null, results::add);
        AgentResult failed = results.poll(5, TimeUnit.SECONDS);
        assertNotNull(failed);
        assertFalse(failed.success);
        assertFalse(failed.cancelled);
        assertTrue(failed.code.contains("set x 1"), "Draft edits must survive mid-run error");
        assertTrue(session.hasHistory(), "Completed tool turn must be committed to session on failure");
    }

    @Test
    void activeStreamingLongerThanIdleTimeoutSucceeds() throws Exception{
        BlockingQueue<AgentResult> results = new LinkedBlockingQueue<>();
        runner.start(AgentRequest.builder()
            .prompt("Slow active stream")
            .limits(new AgentLimits(4, 0, 1000L))
            .provider(new StubProvider(){
                @Override
                public void stream(LlmRequest request, LlmEventListener listener) throws Exception{
                    // Stream for 1.5s (> 1000ms idle timeout) with 300ms heartbeats
                    for(int i = 0; i < 5; i++){
                        Thread.sleep(300L);
                        listener.onEvent(LlmEvent.reasoning("thinking step " + i + "\n"));
                    }
                    listener.onEvent(LlmEvent.text("```mlog\nset a 1\nend\n```"));
                    listener.onEvent(LlmEvent.done());
                }
            }).build(), null, results::add);
        AgentResult ok = results.poll(6, TimeUnit.SECONDS);
        assertNotNull(ok);
        assertTrue(ok.success, "Actively streaming model must not be killed by idle timeout: " + ok.error);
    }
}
