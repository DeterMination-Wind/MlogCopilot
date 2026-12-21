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
        private final TreeMap<Integer, StringBuilder> streamedReasoningText = new TreeMap<>();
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
                case "response.reasoning_text.delta":
                case "response.reasoning.delta": {
                    String delta = string(root, "delta");
                    if(!delta.isEmpty()){
                        chatContext.append(delta);
                        int rIdx = textIndex(root);
                        StringBuilder buf = streamedReasoningText.get(rIdx);
                        if(buf == null) streamedReasoningText.put(rIdx, buf = new StringBuilder());
                        buf.append(delta);
                        listener.onEvent(LlmEvent.reasoning(delta));
                    }
                    break;
                }
                case "response.reasoning_text.done": {
                    String full = string(root, "text");
                    if(!full.isEmpty()){
                        int rIdx = textIndex(root);
                        StringBuilder buf = streamedReasoningText.get(rIdx);
                        if(buf == null || buf.length() == 0){
                            chatContext.append(full);
                            buf = new StringBuilder(full);
                            streamedReasoningText.put(rIdx, buf);
                            listener.onEvent(LlmEvent.reasoning(full));
                        }
                    }
                    break;
                }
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
                    if(done){
                        reasoning.put(index, json(item));
                        // Extract plain reasoning_text if not already streamed so cross-protocol fallback works.
                        if(chatContext.length() == 0){
                            JsonValue rContent = child(item, "content");
                            if(rContent != null && rContent.isArray()){
                                for(JsonValue part : rContent){
                                    String t = string(part, "text");
                                    if(!t.isEmpty()) chatContext.append(t);
                                }
                            }
                        }
                    }
                    break;
            }
        }

        @Override
        void finish(){
            // Synthesize valid reasoning items if provider streamed reasoning_text deltas without output_item.done.
            for(Map.Entry<Integer, StringBuilder> e : streamedReasoningText.entrySet()){
                if(!reasoning.containsKey(e.getKey()) && e.getValue().length() > 0){
                    reasoning.put(e.getKey(), OpenAIJson.synthesizeReasoningItem(e.getValue().toString()));
                }
            }
            // Responses requires reasoning items preceding each function_call AND on text-only turns (DeepSeek V4).
            for(Map.Entry<Integer, String> item : reasoning.entrySet()){
                turnResponseContext.add(item.getValue());
                Map.Entry<Integer, PartialCall> next = calls.higherEntry(item.getKey());
                if(next != null) next.getValue().context.add(item.getValue());
            }
            super.finish();
        }
    }
}
