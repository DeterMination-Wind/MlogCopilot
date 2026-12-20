package mlogcopilot.llm;

import arc.util.serialization.JsonValue;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import static mlogcopilot.llm.JsonSupport.*;

public final class OpenAICompatibleProvider implements LlmProvider{
    private final ProviderCapabilities capabilities;

    public OpenAICompatibleProvider(){
        this(ProviderCapabilities.compatible());
    }

    public OpenAICompatibleProvider(ProviderCapabilities capabilities){
        this.capabilities = capabilities == null ? ProviderCapabilities.compatible() : capabilities;
    }

    @Override
    public ProviderCapabilities capabilities(){
        return capabilities;
    }

    @Override
    public void stream(LlmRequest request, LlmEventListener listener) throws Exception{
        ChatStream stream = new ChatStream(listener);
        try{
            SseHttpClient.post(request, OpenAIJson.chatRequest(request, capabilities, request.streaming), stream);
        }catch(SseHttpClient.HttpStatusException error){
            // Some strict OpenAI-compatible proxies reject stream_options; fall back cleanly once.
            String msg = error.getMessage() == null ? "" : error.getMessage().toLowerCase(Locale.ROOT);
            if(request.streaming && error.statusCode == 400 && msg.contains("stream_options")){
                stream = new ChatStream(listener);
                SseHttpClient.post(request, OpenAIJson.chatRequest(request, capabilities, false), stream);
            }else{
                throw error;
            }
        }
        stream.finish();
    }

    static final class ChatStream extends ProviderStream{
        private final Map<String, Integer> indexes = new HashMap<>();
        private boolean sawFinishReason;

        ChatStream(LlmEventListener listener){
            super(listener);
        }

        @Override
        void receive(String type, JsonValue root){
            emitUsage(child(root, "usage"));
            JsonValue choices = child(root, "choices");
            if(choices == null || choices.size == 0) return;
            JsonValue choice = choices.get(0);
            String finish = string(choice, "finish_reason");
            if(!finish.isEmpty() && !"stop".equals(finish) && !"tool_calls".equals(finish)){
                throw new IllegalStateException("Incomplete chat response · " + finish);
            }

            JsonValue message = child(choice, "message");
            JsonValue delta = message == null ? child(choice, "delta") : message;
            if(!string(delta, "refusal").isEmpty()) throw new IllegalStateException("Provider declined the request");
            text(string(delta, "content"));
            // Some reasoning models require this opaque field verbatim on tool continuations.
            String reasoningDelta = string(delta, "reasoning_content");
            if(!reasoningDelta.isEmpty()){
                chatContext.append(reasoningDelta);
                listener.onEvent(LlmEvent.reasoning(reasoningDelta));
            }

            JsonValue toolCalls = child(delta, "tool_calls");
            if(toolCalls != null){
                int position = 0;
                for(JsonValue item : toolCalls){
                    String id = string(item, "id");
                    Integer known = indexes.get(id);
                    int index = item.getInt("index", known == null ? position : known);
                    position++;
                    PartialCall call = call(index);
                    if(!id.isEmpty()){
                        indexes.put(id, index);
                        if(!call.id.isEmpty() && !call.id.equals(id)) throw new IllegalStateException("Conflicting tool call IDs");
                        call.id = id;
                    }
                    JsonValue function = child(item, "function");
                    String name = string(function, "name");
                    if(!name.equals(call.name)) call.name += name;
                    call.arguments(function, message != null);
                }
            }
            if("tool_calls".equals(finish) && calls.isEmpty()) throw new IllegalStateException("Provider omitted tool calls");
            // Keep stream open if choices finished with stop/tool_calls so a trailing usage chunk before [DONE] can still be received
            if(!finish.isEmpty()) sawFinishReason = true;
            if(message != null) complete = true;
        }

        @Override
        void finish(){
            if(!complete && sawFinishReason) complete = true;
            // A few local Chat Completion servers omit IDs. Both replay sides share this ID.
            for(PartialCall call : calls.values()){
                if(call.id.isEmpty()) call.id = "call_" + UUID.randomUUID().toString().replace("-", "");
            }
            super.finish();
        }
    }
}
