package mlogcopilot.llm;

import arc.util.serialization.JsonValue;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import static mlogcopilot.llm.JsonSupport.*;

public final class OpenAIResponsesProvider implements LlmProvider{
    @Override
    public ProviderCapabilities capabilities(){
        return ProviderCapabilities.responses();
    }

    @Override
    public void stream(LlmRequest request, LlmEventListener listener) throws Exception{
        ResponsesStream stream = new ResponsesStream(listener);
        SseHttpClient.post(request, OpenAIJson.responsesRequest(request, capabilities()), stream);
        stream.finish();
    }

    static final class ResponsesStream extends ProviderStream{
        private final Map<String, Integer> indexes = new HashMap<>();
        private final Set<Integer> streamed = new HashSet<>();
        private final TreeMap<Integer, String> reasoning = new TreeMap<>();
        private int nextIndex;

        ResponsesStream(LlmEventListener listener){
            super(listener);
        }

        @Override
        void receive(String type, JsonValue root){
            switch(type){
                case "response.reasoning_summary_text.delta":
                    listener.onEvent(LlmEvent.reasoning(string(root, "delta")));
                    break;
                case "response.output_text.delta":
                    streamed.add(textIndex(root));
                    text(string(root, "delta"));
                    break;
                case "response.output_text.done":
                    if(streamed.add(textIndex(root))) text(string(root, "text"));
                    break;
                case "response.refusal.delta":
                case "response.refusal.done":
                    throw new IllegalStateException("Provider declined the request");
                case "response.output_item.added":
                case "response.output_item.done":
                    JsonValue item = child(root, "item");
                    if(item != null) output(item, root.getInt("output_index", -1), type.endsWith(".done"));
                    break;
                case "response.function_call_arguments.delta":
                case "response.function_call_arguments.done":
                    int position = root.getInt("output_index", -1);
                    String itemId = string(root, "item_id");
                    if(position < 0 && itemId.isEmpty()){
                        if(calls.size() != 1) throw new IllegalStateException("Missing response tool index");
                        position = calls.firstKey();
                    }
                    int index = index(itemId, position);
                    PartialCall call = call(index);
                    call.id = string(root, "call_id", call.id);
                    call.name = string(root, "name", call.name);
                    if(type.endsWith(".done")) call.arguments(root, true);
                    else call.arguments.append(string(root, "delta"));
                    break;
                case "response.failed":
                case "response.incomplete":
                case "response.cancelled":
                case "response.completed":
                case "response.done":
                    JsonValue response = child(root, "response");
                    result(response == null ? root : response, type.substring("response.".length()));
                    break;
                default:
                    if(root.has("output") || "response".equals(string(root, "object"))) result(root, "completed");
            }
        }

        private void result(JsonValue response, String fallback){
            emitUsage(child(response, "usage"));
            String status = string(response, "status", fallback);
            if(!"completed".equals(status) && !"done".equals(status)){
                String reason = string(child(response, "incomplete_details"), "reason", status);
                throw new IllegalStateException(errorMessage(response, "Incomplete response · " + reason));
            }
            JsonValue output = child(response, "output");
            if(output != null){
                int index = 0;
                for(JsonValue item : output) output(item, index++, true);
            }
            if(!hasText) text(string(response, "output_text"));
            complete = true;
        }

        private int textIndex(JsonValue root){
            int position = root.getInt("output_index", -1);
            String id = string(root, "item_id");
            if(position < 0 && id.isEmpty()) return Math.max(0, nextIndex - 1);
            return index(id, position);
        }

        private int index(String id, int index){
            Integer known = id.isEmpty() ? null : indexes.get(id);
            if(known != null) return known;
            if(index < 0) index = nextIndex;
            nextIndex = Math.max(nextIndex, index + 1);
            if(!id.isEmpty()) indexes.put(id, index);
            return index;
        }

        private void output(JsonValue item, int position, boolean done){
            int index = index(string(item, "id"), position);
            switch(string(item, "type")){
                case "function_call":
                    PartialCall call = call(index);
                    call.id = string(item, "call_id", call.id);
                    call.name = string(item, "name", call.name);
                    call.arguments(item, true);
                    break;
                case "message":
                    JsonValue content = child(item, "content");
                    if(!done || content == null || !streamed.add(index)) break;
                    for(JsonValue part : content){
                        if("refusal".equals(string(part, "type"))) throw new IllegalStateException("Provider declined the request");
                        if("output_text".equals(string(part, "type"))) text(string(part, "text"));
                    }
                    break;
                case "reasoning":
                    if(done) reasoning.put(index, json(item));
                    break;
            }
        }

        @Override
        void finish(){
            // Responses requires the reasoning items preceding each function_call on replay.
            for(Map.Entry<Integer, String> item : reasoning.entrySet()){
                Map.Entry<Integer, PartialCall> next = calls.higherEntry(item.getKey());
                if(next != null) next.getValue().context.add(item.getValue());
            }
            super.finish();
        }
    }
}
