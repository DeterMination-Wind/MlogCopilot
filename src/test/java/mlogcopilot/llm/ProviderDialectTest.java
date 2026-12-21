package mlogcopilot.llm;

import arc.util.serialization.JsonValue;
import mlogcopilot.agent.AgentLimits;
import mlogcopilot.agent.AgentRequest;
import mlogcopilot.agent.AgentResult;
import mlogcopilot.agent.AgentRunner;
import mlogcopilot.agent.AgentTask;
import mlogcopilot.game.GameSnapshot;
import mlogcopilot.llm.OpenAICompatibleProvider.ChatStream;
import mlogcopilot.llm.OpenAIResponsesProvider.ResponsesStream;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class ProviderDialectTest{
    @Test
    void deepSeekChatCapturesReasoningAliasesAndPassesBackOnTextAndToolTurns(){
        List<LlmEvent> events = new ArrayList<>();
        ChatStream stream = new ChatStream(events::add);
        // Simulate vLLM/relay alias delta.reasoning + delta.reasoning_text
        stream.accept("", "{\"choices\":[{\"delta\":{\"reasoning\":\"step 1 \"}}]}");
        stream.accept("", "{\"choices\":[{\"delta\":{\"reasoning_text\":\"step 2\",\"content\":\"done\"}}]}");
        stream.accept("", "{\"choices\":[{\"finish_reason\":\"stop\"}]}");
        stream.accept("", "[DONE]");
        stream.finish();

        LlmEvent done = events.get(events.size() - 1);
        assertEquals(LlmEvent.Type.DONE, done.type);
        assertEquals("step 1 step 2", done.reasoningContent());

        // Text-only turn must preserve reasoning_content on next Chat Completions turn
        LlmTurn textTurn = new LlmTurn("done", Collections.<LlmEvent>emptyList(), Collections.<String>emptyList(),
            done.reasoningContent(), "", Collections.<String>emptyList());
        // Tool turn with empty reasoning under DeepSeek thinking must emit reasoning_content: ""
        LlmTurn emptyReasoningToolTurn = new LlmTurn("", List.of(LlmEvent.toolCall("c1", "inspect", "{}")), List.of("{}"));

        LlmRequest req = LlmRequest.builder()
            .endpoint("https://api.deepseek.com/chat/completions")
            .model("deepseek-v4-pro")
            .userPrompt("hello")
            .thinkingEnabled(true)
            .history(List.of(textTurn, emptyReasoningToolTurn))
            .followUp("continue")
            .build();
        JsonValue body = JsonSupport.parse(OpenAIJson.chatRequest(req, ProviderCapabilities.deepseek()));
        JsonValue messages = body.get("messages");
        assertEquals("step 1 step 2", messages.get(1).getString("reasoning_content"));
        assertTrue(messages.get(2).has("reasoning_content"));
        assertEquals("", messages.get(2).getString("reasoning_content"));
        assertEquals("enabled", body.get("thinking").getString("type"));
    }

    @Test
    void deepSeekResponsesCapturesReasoningTextDeltaAndPassesBackAndDisablesWithEffortNone(){
        List<LlmEvent> events = new ArrayList<>();
        ResponsesStream stream = new ResponsesStream(events::add);
        stream.accept("response.reasoning_text.delta", "{\"output_index\":0,\"delta\":\"think A\"}");
        stream.accept("response.reasoning_text.delta", "{\"output_index\":0,\"delta\":\" think B\"}");
        stream.accept("response.output_text.delta", "{\"output_index\":1,\"delta\":\"answer\"}");
        stream.accept("response.completed", "{\"response\":{\"status\":\"completed\"}}");
        stream.finish();

        LlmEvent done = events.get(events.size() - 1);
        assertEquals(LlmEvent.Type.DONE, done.type);
        assertEquals("think A think B", done.reasoningContent());
        assertEquals(1, done.responseReasoningItems().size());
        assertTrue(done.responseReasoningItems().get(0).contains("\"reasoning_text\""));

        LlmTurn textTurn = new LlmTurn("answer", Collections.<LlmEvent>emptyList(), Collections.<String>emptyList(),
            done.reasoningContent(), "", done.responseReasoningItems());
        LlmRequest req = LlmRequest.builder()
            .endpoint("https://api.deepseek.com/v1/responses")
            .model("deepseek-v4.1-flash")
            .userPrompt("start")
            .thinkingEnabled(false)
            .history(List.of(textTurn))
            .followUp("next")
            .build();
        JsonValue body = JsonSupport.parse(OpenAIJson.responsesRequest(req, ProviderCapabilities.responses()));
        assertEquals("none", body.get("reasoning").getString("effort"));
        JsonValue input = body.get("input");
        assertEquals("reasoning", input.get(1).getString("type"));
        assertEquals("think A think B", input.get(1).get("content").get(0).getString("text"));
        assertEquals("assistant", input.get(2).getString("role"));
    }

    @Test
    void geminiThoughtSignatureExtraContentRoundTripsVerbatimOnToolCalls(){
        List<LlmEvent> events = new ArrayList<>();
        ChatStream stream = new ChatStream(events::add);
        stream.accept("", """
            {"choices":[{"delta":{"tool_calls":[
              {"index":0,"id":"call_g1","type":"function","function":{"name":"inspect","arguments":"{}"},
               "extra_content":{"google":{"thought_signature":"AY89a18IwQsQ8in"}}}
            ]}}]}
            """);
        stream.accept("", "{\"choices\":[{\"finish_reason\":\"tool_calls\"}]}");
        stream.accept("", "[DONE]");
        stream.finish();

        LlmEvent call = events.get(0);
        assertEquals(LlmEvent.Type.TOOL_CALL, call.type);
        assertTrue(call.toolExtraJson().contains("AY89a18IwQsQ8in"));

        LlmTurn turn = new LlmTurn("", List.of(call), List.of("{}"));
        LlmRequest req = LlmRequest.builder()
            .endpoint("https://generativelanguage.googleapis.com/v1beta/openai/chat/completions")
            .model("gemini-3-pro-preview")
            .userPrompt("check")
            .history(List.of(turn))
            .build();
        JsonValue body = JsonSupport.parse(OpenAIJson.chatRequest(req, ProviderCapabilities.compatible()));
        JsonValue tc = body.get("messages").get(1).get("tool_calls").get(0);
        assertEquals("AY89a18IwQsQ8in", tc.get("extra_content").get("google").getString("thought_signature"));
    }

    @Test
    void openRouterAndMiniMaxReasoningDetailsAggregateAndReplayVerbatim(){
        List<LlmEvent> events = new ArrayList<>();
        ChatStream stream = new ChatStream(events::add);
        stream.accept("", """
            {"choices":[{"delta":{"reasoning_details":[
              {"index":0,"id":"r1","type":"reasoning.text","text":"part1 "},
              {"index":1,"id":"r2","type":"reasoning.encrypted","data":"ENC_DATA"}
            ]}}]}
            """);
        stream.accept("", """
            {"choices":[{"delta":{"reasoning_details":[
              {"index":0,"id":"r1","type":"reasoning.text","text":"part2","signature":"sig123"}
            ],"tool_calls":[{"index":0,"id":"c1","function":{"name":"inspect","arguments":"{}"}}]}}]}
            """);
        stream.accept("", "{\"choices\":[{\"finish_reason\":\"tool_calls\"}]}");
        stream.accept("", "[DONE]");
        stream.finish();

        LlmEvent done = events.get(events.size() - 1);
        assertTrue(done.reasoningDetailsJson().contains("part1 part2"));
        assertTrue(done.reasoningDetailsJson().contains("ENC_DATA"));

        LlmEvent toolCall = null;
        for(LlmEvent e : events){
            if(e.type == LlmEvent.Type.TOOL_CALL){
                toolCall = e;
                break;
            }
        }
        assertNotNull(toolCall);
        LlmTurn turn = new LlmTurn("", List.of(toolCall), List.of("{}"), "", done.reasoningDetailsJson(), Collections.<String>emptyList());
        LlmRequest req = LlmRequest.builder()
            .endpoint("https://api.minimax.io/v1/chat/completions")
            .model("MiniMax-M2.5")
            .userPrompt("go")
            .thinkingEnabled(true)
            .history(List.of(turn))
            .build();
        JsonValue body = JsonSupport.parse(OpenAIJson.chatRequest(req, ProviderCapabilities.compatible()));
        assertTrue(body.getBoolean("reasoning_split"));
        JsonValue details = body.get("messages").get(1).get("reasoning_details");
        assertEquals(2, details.size);
        assertEquals("part1 part2", details.get(0).getString("text"));
        assertEquals("sig123", details.get(0).getString("signature"));
        assertEquals("ENC_DATA", details.get(1).getString("data"));
    }

    @Test
    void providerSpecificParametersForOpenAiKimiGlmAndDashScope(){
        LlmRequest o3 = LlmRequest.builder()
            .endpoint("https://api.openai.com/v1/chat/completions")
            .model("o3-mini")
            .userPrompt("x")
            .maxOutputTokens(4096)
            .temperature(0.2)
            .build();
        String o3Body = OpenAIJson.chatRequest(o3, ProviderCapabilities.compatible());
        assertTrue(o3Body.contains("\"max_completion_tokens\":4096"));
        assertFalse(o3Body.contains("\"max_tokens\""));
        assertFalse(o3Body.contains("\"temperature\""));

        LlmRequest kimi = LlmRequest.builder()
            .endpoint("https://api.moonshot.cn/v1/chat/completions")
            .model("kimi-k3.1-pro")
            .userPrompt("x")
            .temperature(0.2)
            .build();
        assertFalse(OpenAIJson.chatRequest(kimi, ProviderCapabilities.compatible()).contains("\"temperature\""));

        LlmRequest glm = LlmRequest.builder()
            .endpoint("https://open.bigmodel.cn/api/paas/v4/chat/completions")
            .model("glm-4.7")
            .userPrompt("x")
            .thinkingEnabled(true)
            .build();
        String glmBody = OpenAIJson.chatRequest(glm, ProviderCapabilities.compatible());
        assertTrue(glmBody.contains("\"thinking\":{\"type\":\"enabled\"}"));
        assertTrue(glmBody.contains("\"clear_thinking\":false"));

        LlmRequest qwen = LlmRequest.builder()
            .endpoint("https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions")
            .model("qwen3-coder-plus")
            .userPrompt("x")
            .thinkingEnabled(false)
            .build();
        assertTrue(OpenAIJson.chatRequest(qwen, ProviderCapabilities.compatible()).contains("\"enable_thinking\":false"));
    }

    @Test
    void agentRunnerAutoRecoversFromDeepSeekReasoningText400() throws Exception{
        AtomicInteger attempts = new AtomicInteger();
        LlmProvider mock = new LlmProvider(){
            @Override
            public ProviderCapabilities capabilities(){
                return ProviderCapabilities.deepseek();
            }

            @Override
            public void stream(LlmRequest request, LlmEventListener listener) throws Exception{
                int n = attempts.incrementAndGet();
                if(n == 1){
                    assertTrue(request.thinkingEnabled);
                    throw new IllegalStateException("HTTP 400 · invalid_request_error · The `reasoning_text` in the thinking mode must be passed back to the API.");
                }
                assertFalse(request.thinkingEnabled);
                listener.onEvent(LlmEvent.text("```mlog\nset a 1\nend\n```"));
                listener.onEvent(LlmEvent.done());
            }
        };

        AgentRunner runner = new AgentRunner();
        try{
            java.util.concurrent.BlockingQueue<AgentResult> results = new java.util.concurrent.LinkedBlockingQueue<>();
            AgentRequest req = AgentRequest.builder()
                .task(AgentTask.GENERATE)
                .prompt("set a to 1")
                .provider(mock)
                .endpoint("https://api.deepseek.com/chat/completions")
                .model("deepseek-v4.1-flash")
                .thinkingEnabled(true)
                .limits(AgentLimits.defaults())
                .snapshot(GameSnapshot.empty())
                .build();
            runner.start(req, null, results::add);
            AgentResult res = results.poll(10, java.util.concurrent.TimeUnit.SECONDS);
            assertNotNull(res);
            assertTrue(res.success, "Should recover via non-thinking fallback: " + res.error);
            assertEquals(2, attempts.get());
            assertTrue(res.code.contains("set a 1"));
        }finally{
            runner.shutdown();
        }
    }

    @Test
    void autoMaxOutputModeOmitsMaxTokensOnWireAndInvalidMaxTokensAutoRecovers() throws Exception{
        AtomicInteger attempts = new AtomicInteger();
        LlmProvider autoMock = new LlmProvider(){
            @Override
            public ProviderCapabilities capabilities(){
                return ProviderCapabilities.deepseek();
            }

            @Override
            public void stream(LlmRequest request, LlmEventListener listener){
                attempts.incrementAndGet();
                assertEquals(0, request.maxOutputTokens, "Auto mode must omit max_tokens on wire");
                listener.onEvent(LlmEvent.text("```mlog\nset a 1\nend\n```"));
                listener.onEvent(LlmEvent.done());
            }
        };
        AgentRunner runner = new AgentRunner();
        try{
            java.util.concurrent.BlockingQueue<AgentResult> results = new java.util.concurrent.LinkedBlockingQueue<>();
            AgentRequest autoReq = AgentRequest.builder()
                .task(AgentTask.GENERATE)
                .prompt("set a to 1")
                .provider(autoMock)
                .endpoint("https://api.deepseek.com/chat/completions")
                .model("deepseek-v4.1-flash")
                .maxOutputTokens(0)
                .limits(AgentLimits.defaults())
                .snapshot(GameSnapshot.empty())
                .build();
            runner.start(autoReq, null, results::add);
            AgentResult res = results.poll(10, java.util.concurrent.TimeUnit.SECONDS);
            assertNotNull(res);
            assertTrue(res.success, res.error);
            assertEquals(1, attempts.get());

            // Manual oversized max_tokens hitting DeepSeek's [1, 393216] range must auto-clamp and retry
            AtomicInteger clampAttempts = new AtomicInteger();
            LlmProvider clampMock = new LlmProvider(){
                @Override
                public ProviderCapabilities capabilities(){
                    return ProviderCapabilities.deepseek();
                }

                @Override
                public void stream(LlmRequest request, LlmEventListener listener){
                    int n = clampAttempts.incrementAndGet();
                    if(n == 1){
                        assertEquals(1_048_576, request.maxOutputTokens);
                        throw new IllegalStateException("HTTP 400 · invalid_request_error · Invalid max_tokens value, the valid range of max_tokens is [1, 393216]");
                    }
                    assertEquals(393_216, request.maxOutputTokens);
                    listener.onEvent(LlmEvent.text("```mlog\nset a 2\nend\n```"));
                    listener.onEvent(LlmEvent.done());
                }
            };
            AgentRequest manualReq = AgentRequest.builder()
                .task(AgentTask.GENERATE)
                .prompt("set a to 2")
                .provider(clampMock)
                .endpoint("https://api.deepseek.com/chat/completions")
                .model("deepseek-v4.1-flash")
                .maxOutputTokens(1_048_576)
                .limits(AgentLimits.defaults())
                .snapshot(GameSnapshot.empty())
                .build();
            runner.start(manualReq, null, results::add);
            AgentResult res2 = results.poll(10, java.util.concurrent.TimeUnit.SECONDS);
            assertNotNull(res2);
            assertTrue(res2.success, res2.error);
            assertEquals(2, clampAttempts.get());
        }finally{
            runner.shutdown();
        }
    }
}
