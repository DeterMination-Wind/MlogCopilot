package mlogcopilot.agent;

import mlogcopilot.llm.*;
import org.junit.jupiter.api.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

import static org.junit.jupiter.api.Assertions.*;

class AgentRunnerTest{
    private final AgentRunner runner = new AgentRunner();
    private final BlockingQueue<AgentResult> results = new LinkedBlockingQueue<>();
    private final List<AgentEvent> log = new CopyOnWriteArrayList<>();

    @AfterEach void stop(){ runner.shutdown(); }

    private AgentResult result() throws InterruptedException{
        AgentResult result = results.poll(6, TimeUnit.SECONDS);
        assertNotNull(result, "Workflow did not complete");
        return result;
    }

    private abstract static class Provider implements LlmProvider{
        @Override public ProviderCapabilities capabilities(){ return ProviderCapabilities.compatible(); }
    }

    private AgentHandle start(AgentRequest.Builder request){
        return runner.start(request.build(), log::add, results::add);
    }

    @Test void askPlanAndNativeToolRepliesAreConfinedToTheRun() throws Exception{
        List<LlmRequest> received = new ArrayList<>();
        AtomicReference<PlayerQuestion> player = new AtomicReference<>();
        start(AgentRequest.builder().currentCode("end").prompt("Count")
            .limits(new AgentLimits(1, 1, 2000)).streaming(false)
            .askPlayer(q -> { player.set(q); q.answer("message1"); })
            .provider(new Provider(){
                public void stream(LlmRequest request, LlmEventListener listener){
                    received.add(request);
                    if(received.size() == 1){
                        listener.onEvent(LlmEvent.text("This preamble must not become code."));
                        listener.onEvent(LlmEvent.toolCall("p", "update_plan", "{\"steps\":[\"inspect\",\"write\"],\"completed\":1}"));
                        listener.onEvent(LlmEvent.toolCall("u", "ask_user", "{\"question\":\"Which?\",\"options\":[\"message1\",\"message2\"]}"));
                    }else listener.onEvent(LlmEvent.text("OK\n\u0060\u0060\u0060mlog\nset a 42\nend\n\u0060\u0060\u0060\n"));
                }
            }));
        AgentResult result = result();
        assertTrue(result.success, result.error);
        assertEquals("set a 42\nend", result.code);
        assertEquals(2, received.size());
        assertFalse(received.get(0).streaming);
        assertEquals(20, received.get(0).tools.size());
        assertTrue(received.get(1).tools.isEmpty(), "Final answer allowed after last tool round");
        LlmTurn turn = received.get(1).history.get(0);
        assertEquals("u", turn.calls.get(1).id);
        assertEquals("message1", JsonSupport.parse(turn.outputs.get(1)).getString("answer"));
        assertFalse(player.get().answer("message2"));
        assertTrue(log.stream().anyMatch(e -> e.phase == AgentPhase.PLAN && e.message.contains("1/2")));
        float last = 0;
        for(AgentEvent event : log){
            assertTrue(event.progress >= last);
            last = event.progress;
        }
        assertEquals(1f, last);
    }

    @Test void cancellationWakesPendingQuestionAndDeliversOneResult() throws Exception{
        BlockingQueue<PlayerQuestion> pending = new LinkedBlockingQueue<>();
        AgentHandle handle = start(AgentRequest.builder().askPlayer(pending::add).provider(new Provider(){
            public void stream(LlmRequest request, LlmEventListener listener){
                listener.onEvent(LlmEvent.toolCall("id", "ask_user", "{\"question\":\"Which?\"}"));
            }
        }));
        PlayerQuestion q = pending.poll(3, TimeUnit.SECONDS);
        assertNotNull(q);
        handle.cancel();
        assertTrue(result().cancelled);
        assertFalse(q.await(500).success);
        assertFalse(q.answer("late"));
        assertTrue(results.isEmpty());
    }

    @Test void failedToolArgumentsDoNotFallBackToAnUnintendedAction() throws Exception{
        AtomicReference<LlmRequest> next = new AtomicReference<>();
        start(AgentRequest.builder().provider(new Provider(){
            public void stream(LlmRequest request, LlmEventListener listener){
                if(request.history.isEmpty()) listener.onEvent(LlmEvent.toolCall("bad", "get_game_context", "[]"));
                else{
                    next.set(request);
                    listener.onEvent(LlmEvent.text("end"));
                }
            }
        }));
        assertTrue(result().success);
        assertTrue(next.get().history.get(0).outputs.get(0).contains("error"));
    }

    @Test void analysisNeverOverwritesTheDraft() throws Exception{
        start(AgentRequest.builder().currentCode("end").task(AgentTask.ANALYZE_BUG).provider(new Provider(){
            public void stream(LlmRequest request, LlmEventListener listener){ listener.onEvent(LlmEvent.text("The program ends.")); }
        }));
        AgentResult result = result();
        assertTrue(result.success);
        assertEquals("end", result.code);
        assertEquals("The program ends.", result.report);
        assertNull(result.validation);
    }

    @Test void repairSeesDiagnosticsAndStopsOnIdenticalCandidate() throws Exception{
        List<LlmRequest> inputs = new ArrayList<>();
        start(AgentRequest.builder().provider(new Provider(){
            public void stream(LlmRequest request, LlmEventListener listener){
                inputs.add(request);
                listener.onEvent(LlmEvent.text("totally_invalid x"));
            }
        }));
        AgentResult result = result();
        assertFalse(result.success);
        assertEquals(2, inputs.size());
        assertTrue(inputs.get(1).followUp.contains("DIAGNOSTICS"));
        assertTrue(result.validation.hasErrors());
    }

    @Test void timeoutEndsStreamAndWorkerCanBeReused() throws Exception{
        start(AgentRequest.builder().limits(new AgentLimits(1, 0, 1000)).provider(new Provider(){
            public void stream(LlmRequest request, LlmEventListener listener) throws Exception{ Thread.sleep(20000); }
        }));
        AgentResult error = result();
        assertFalse(error.success);
        assertFalse(error.cancelled);
        assertTrue(error.error.contains("timed out"));
        start(AgentRequest.builder().provider(new Provider(){
            public void stream(LlmRequest request, LlmEventListener listener){ listener.onEvent(LlmEvent.text("end")); }
        }));
        assertTrue(result().success);
    }

    @Test void dsmlLeakedToolCallExecutesAndNeverPollutesCode() throws Exception{
        AtomicInteger calls = new AtomicInteger();
        String leaked = "<\uFF5CDSML\uFF5Ccalls>\n" +
            "<\uFF5CDSML\uFF5Cinvoke name=\"validate_mlog\">\n" +
            "<\uFF5CDSML\uFF5Cparameter name=\"code\" string=\"true\">set a 1\nend</\uFF5CDSML\uFF5Cparameter>\n" +
            "</\uFF5CDSML\uFF5Cinvoke>\n" +
            "</\uFF5CDSML\uFF5Ccalls>";
        start(AgentRequest.builder().limits(new AgentLimits(2, 1, 2000)).provider(new Provider(){
            public void stream(LlmRequest request, LlmEventListener listener){
                if(calls.incrementAndGet() == 1) listener.onEvent(LlmEvent.text(leaked));
                else listener.onEvent(LlmEvent.text("```mlog\nset a 1\nend\n```"));
            }
        }));
        AgentResult result = result();
        assertTrue(result.success, result.error);
        assertEquals("set a 1\nend", result.code);
        assertEquals(2, calls.get());
    }

    @Test void dsmlCodeIsSalvagedWhenToolBudgetIsExhausted() throws Exception{
        String leaked = "<\uFF5CDSML\uFF5Ccalls>\n" +
            "<\uFF5CDSML\uFF5Cinvoke name=\"validate_mlog\">\n" +
            "<\uFF5CDSML\uFF5Cparameter name=\"code\" string=\"true\"># params\nset count 6\nend</\uFF5CDSML\uFF5Cparameter>\n" +
            "</\uFF5CDSML\uFF5Cinvoke>\n" +
            "</\uFF5CDSML\uFF5Ccalls>";
        assertEquals("# params\nset count 6\nend", AgentRunner.extractCode(leaked));
        assertThrows(IllegalStateException.class, () -> AgentRunner.extractCode("--- current\n+++ proposed\n+set a 1\n"));
        assertThrows(IllegalStateException.class, () -> AgentRunner.extractCode("<\uFF5CDSML\uFF5Ccalls><\uFF5CDSML\uFF5Cinvoke name=\"get_game_context\"></\uFF5CDSML\uFF5Cinvoke></\uFF5CDSML\uFF5Ccalls>"));
    }

    @Test void rejectEmptyAmbiguousAndUnfinishedCandidates(){
        String marker = "\u0060\u0060\u0060";
        assertThrows(IllegalStateException.class, () -> AgentRunner.extractCode(""));
        assertThrows(IllegalStateException.class, () -> AgentRunner.extractCode(marker + "mlog\nend"));
        assertThrows(IllegalStateException.class, () -> AgentRunner.extractCode((marker + "\nend\n" + marker + "\n").repeat(2)));
    }
}
