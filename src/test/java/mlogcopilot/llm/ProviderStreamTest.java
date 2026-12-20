package mlogcopilot.llm;

import arc.util.serialization.JsonValue;
import mlogcopilot.llm.OpenAICompatibleProvider.ChatStream;
import mlogcopilot.llm.OpenAIResponsesProvider.ResponsesStream;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ProviderStreamTest{
    @Test
    void chatInterleavedFragmentsReplayByIndexAndCallId(){
        List<LlmEvent> events = new ArrayList<>();
        ChatStream stream = new ChatStream(events::add);
        stream.accept("", """
            {"choices":[{"delta":{"reasoning_content":"opaque","tool_calls":[
              {"index":1,"id":"b","function":{"name":"inspect","arguments":"{"}},
              {"index":0,"id":"a","function":{"name":"ask_user","arguments":"{"}}
            ]}}]}
            """);
        stream.accept("", """
            {"choices":[{"delta":{"tool_calls":[
              {"index":0,"function":{"arguments":"\\"question\\":\\"哪一台？\\"}"}},
              {"index":1,"function":{"arguments":"}"}}
            ]}}]}
            """);
        assertEquals(1, events.size());
        assertEquals(LlmEvent.Type.REASONING_SUMMARY_DELTA, events.get(0).type);
        assertEquals("opaque", events.get(0).text);
        stream.accept("", "{\"choices\":[{\"finish_reason\":\"tool_calls\"}]}");
        stream.accept("", "[DONE]");
        stream.finish();

        assertEquals(4, events.size());
        assertEquals(LlmEvent.Type.DONE, events.get(3).type);
        assertEquals("a", events.get(1).id);
        assertEquals(6, events.get(1).continuationLength());
        assertEquals(0, events.get(2).continuationLength());
        assertEquals("哪一台？", JsonSupport.parse(events.get(1).arguments).getString("question"));
        assertEquals("{}", events.get(2).arguments);

        String reply = "左侧\n\"A\"";
        LlmTurn turn = new LlmTurn("checking", events.subList(1, 3), List.of(reply, "ok"));
        events.clear();
        LlmRequest request = LlmRequest.builder().userPrompt("generate").history(List.of(turn)).build()
            .toBuilder().followUp("repair").streaming(false).build();
        JsonValue body = JsonSupport.parse(OpenAIJson.chatRequest(request, ProviderCapabilities.deepseek()));
        assertFalse(body.getBoolean("stream"));
        JsonValue messages = body.get("messages");
        assertEquals(5, messages.size);
        assertEquals("assistant", messages.get(1).getString("role"));
        assertEquals("opaque", messages.get(1).getString("reasoning_content"));
        assertEquals("inspect", messages.get(1).get("tool_calls").get(1).get("function").getString("name"));
        assertEquals("tool", messages.get(2).getString("role"));
        assertEquals("a", messages.get(2).getString("tool_call_id"));
        assertEquals(reply, messages.get(2).getString("content"));
        assertEquals("b", messages.get(3).getString("tool_call_id"));
        assertEquals("repair", messages.get(4).getString("content"));
    }

    @Test
    void responsesReplayReasoningAndCallsWithoutDuplicateDoneEvents(){
        List<LlmEvent> events = new ArrayList<>();
        ResponsesStream stream = new ResponsesStream(events::add);
        stream.accept("response.output_item.done", """
            {"output_index":0,"item":{"type":"reasoning","id":"rs_1","summary":[],"encrypted_content":"blob"}}
            """);
        stream.accept("", """
            {"type":"response.output_item.added","output_index":1,"item":{"type":"function_call","id":"fc_1","call_id":"call_1","name":"ask_user"}}
            """);
        stream.accept("", """
            {"type":"response.output_item.added","output_index":2,"item":{"type":"function_call","id":"fc_2","call_id":"call_2","name":"inspect"}}
            """);
        stream.accept("response.function_call_arguments.delta", "{\"item_id\":\"fc_2\",\"delta\":\"{\"}");
        stream.accept("response.function_call_arguments.delta", "{\"item_id\":\"fc_1\",\"delta\":\"{\"}");
        stream.accept("response.function_call_arguments.done", "{\"item_id\":\"fc_1\",\"arguments\":\"{\\\"n\\\":1}\"}");
        stream.accept("response.function_call_arguments.delta", "{\"item_id\":\"fc_2\",\"delta\":\"}\"}");
        stream.accept("response.output_item.done", """
            {"output_index":1,"item":{"type":"function_call","id":"fc_1","call_id":"call_1","name":"ask_user","arguments":"{\\"n\\":1}"}}
            """);
        stream.accept("response.completed", "{\"response\":{\"status\":\"completed\"}}");
        stream.finish();
        assertEquals(3, events.size());
        assertEquals("call_1", events.get(0).id);
        assertTrue(events.get(0).continuationLength() > 0);
        assertEquals("{\"n\":1}", events.get(0).arguments);
        assertEquals("{}", events.get(1).arguments);
        LlmTurn turn = new LlmTurn("", events.subList(0, 2), List.of("yes", "done"));
        LlmRequest request = LlmRequest.builder().userPrompt("original").history(List.of(turn)).build();
        JsonValue input = JsonSupport.parse(OpenAIJson.responsesRequest(request, ProviderCapabilities.responses())).get("input");
        assertEquals(6, input.size);
        assertEquals("reasoning", input.get(1).getString("type"));
        assertEquals("blob", input.get(1).getString("encrypted_content"));
        assertEquals("function_call", input.get(2).getString("type"));
        assertEquals("call_2", input.get(3).getString("call_id"));
        assertEquals("function_call_output", input.get(4).getString("type"));
        assertEquals("call_1", input.get(4).getString("call_id"));
        assertEquals("yes", input.get(4).getString("output"));
    }

    @Test
    void unindexedSingleResponsesCallAndChatFragmentsWithOnlyIds(){
        List<LlmEvent> events = new ArrayList<>();
        ResponsesStream stream = new ResponsesStream(events::add);
        stream.accept("response.output_item.added", """
            {"item":{"type":"function_call","id":"fc1","call_id":"id1","name":"inspect"}}
            """);
        stream.accept("response.function_call_arguments.done", "{\"arguments\":\"{}\"}");
        stream.accept("response.completed", "{}");
        stream.finish();
        assertEquals("id1", events.get(0).id);
        assertEquals("{}", events.get(0).arguments);
        events.clear();
        ChatStream chat = new ChatStream(events::add);
        chat.accept("", """
            {"choices":[{"delta":{"tool_calls":[
              {"id":"a","function":{"name":"a","arguments":"{}"}},
              {"id":"b","function":{"name":"b","arguments":"{"}}
            ]}}]}
            """);
        chat.accept("", """
            {"choices":[{"delta":{"tool_calls":[{"id":"b","function":{"arguments":"}"}}]}}]}
            """);
        chat.accept("", "[DONE]");
        chat.finish();
        assertEquals("{}", events.get(1).arguments);
    }

    @Test
    void completedSummaryDoesNotRepeatStreamedText(){
        List<LlmEvent> events = new ArrayList<>();
        ResponsesStream stream = new ResponsesStream(events::add);
        stream.accept("", "{\"type\":\"response.output_text.delta\",\"delta\":\"hello\",\"output_index\":0}");
        assertEquals(1, events.size());
        stream.accept("response.completed", """
            {"response":{"output":[{"type":"message","content":[{"type":"output_text","text":"hello"}]}]}}
            """);
        stream.finish();
        assertEquals(2, events.size());
        assertEquals("hello", events.get(0).text);
    }

    @Test
    void nonStreamingResponsesCallAndJsonObjectArguments(){
        List<LlmEvent> events = new ArrayList<>();
        ResponsesStream stream = new ResponsesStream(events::add);
        stream.accept("json", """
            {"object":"response","output":[{"type":"function_call","call_id":"a","name":"ask_user","arguments":{"n":42}}]}
            """);
        stream.finish();
        assertEquals(2, events.size());
        assertEquals(42, JsonSupport.parse(events.get(0).arguments).getInt("n"));
    }

    @Test
    void brokenResponsesDoNotCommitToolCalls(){
        ChatStream stream = new ChatStream(event -> fail("partial event dispatched"));
        stream.accept("", """
            {"choices":[{"delta":{"tool_calls":[{"index":0,"function":{"name":"ask_user","arguments":"{"}}]}}]}
            """);
        assertThrows(IllegalStateException.class, stream::finish);
        assertThrows(IllegalStateException.class, () -> stream.accept("", "{\"choices\":[{\"finish_reason\":\"length\"}]}"));
        ResponsesStream responses = new ResponsesStream(event -> fail());
        Exception error = assertThrows(IllegalStateException.class, () -> responses.accept("response.failed",
            "{\"response\":{\"error\":{\"message\":\"capacity\"}}}"));
        assertTrue(error.getMessage().contains("capacity"));
        assertThrows(IllegalStateException.class, () -> responses.accept("response.incomplete", "{}"));
        assertThrows(IllegalStateException.class, () -> responses.accept("", "{invalid"));
    }

    @Test
    void parserSupportsBomCrAndEmptyDataLines(){
        List<String> events = new ArrayList<>();
        SseParser parser = new SseParser((type, data) -> events.add(type + "|" + data));
        parser.feed("\ufeffevent: lost\r\r: heartbeat\revent: item\r");
        parser.feed("\ndata:\rdata: second\r\r");
        parser.finish();
        assertEquals(List.of("item|\nsecond"), events);
    }
}
