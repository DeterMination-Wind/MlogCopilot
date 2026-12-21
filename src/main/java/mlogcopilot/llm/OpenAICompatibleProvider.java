package mlogcopilot.llm;

import arc.util.serialization.JsonValue;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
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
        private final List<ReasoningDetailPart> reasoningDetails = new ArrayList<>();
        private final Map<String, ReasoningDetailPart> reasoningDetailsByKey = new LinkedHashMap<>();
        private String pendingDeltaExtraJson = "";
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

            // Capture reasoning text across all OpenAI-compatible provider dialects:
            // DeepSeek / Kimi / GLM / Qwen -> reasoning_content
            // vLLM (new) / OpenRouter -> reasoning
            // DeepSeek V4 / relays -> reasoning_text
            String reasoningDelta = string(delta, "reasoning_content");
            if(reasoningDelta.isEmpty()) reasoningDelta = string(delta, "reasoning");
            if(reasoningDelta.isEmpty()) reasoningDelta = string(delta, "reasoning_text");
            if(!reasoningDelta.isEmpty()){
                chatContext.append(reasoningDelta);
                listener.onEvent(LlmEvent.reasoning(reasoningDelta));
            }

            // Capture OpenRouter & MiniMax M2/M2.5 structured reasoning_details array verbatim.
            JsonValue details = child(delta, "reasoning_details");
            if(details != null && details.isArray()){
                absorbReasoningDetails(details, !reasoningDelta.isEmpty());
            }

            // Capture Gemini/Vertex delta-level extra_content (thought_signature) if emitted before tool_calls.
            JsonValue deltaExtra = child(delta, "extra_content");
            if(deltaExtra != null && deltaExtra.isObject()){
                pendingDeltaExtraJson = json(deltaExtra);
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
                    JsonValue extra = child(item, "extra_content");
                    if(extra != null && extra.isObject()){
                        call.extraJson = json(extra);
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

        private void absorbReasoningDetails(JsonValue details, boolean alreadyEmittedPlainReasoning){
            int pos = 0;
            for(JsonValue entry : details){
                if(entry == null || !entry.isObject()){
                    pos++;
                    continue;
                }
                String entryType = string(entry, "type");
                String entryId = string(entry, "id");
                int idx = entry.has("index") ? entry.getInt("index", pos) : pos;
                String key = !entryId.isEmpty() ? ("id:" + entryId + ":" + entryType) : ("idx:" + idx + ":" + entryType);
                ReasoningDetailPart part = reasoningDetailsByKey.get(key);
                if(part == null){
                    part = new ReasoningDetailPart(entry);
                    reasoningDetailsByKey.put(key, part);
                    reasoningDetails.add(part);
                }else{
                    part.merge(entry);
                }
                if(!alreadyEmittedPlainReasoning){
                    String visible = string(entry, "text");
                    if(visible.isEmpty()) visible = string(entry, "summary");
                    if(!visible.isEmpty()){
                        listener.onEvent(LlmEvent.reasoning(visible));
                    }
                }
                pos++;
            }
        }

        private String serializeReasoningDetails(){
            if(reasoningDetails.isEmpty()) return "";
            StringBuilder out = new StringBuilder("[");
            for(int i = 0; i < reasoningDetails.size(); i++){
                if(i > 0) out.append(',');
                out.append(reasoningDetails.get(i).toJson());
            }
            return out.append(']').toString();
        }

        @Override
        void finish(){
            if(!complete && sawFinishReason) complete = true;
            // A few local Chat Completion servers omit IDs. Both replay sides share this ID.
            boolean attachedDeltaExtra = false;
            for(PartialCall call : calls.values()){
                if(call.id.isEmpty()) call.id = "call_" + UUID.randomUUID().toString().replace("-", "");
                if(!attachedDeltaExtra && call.extraJson.isEmpty() && !pendingDeltaExtraJson.isEmpty()){
                    call.extraJson = pendingDeltaExtraJson;
                    attachedDeltaExtra = true;
                }
            }
            reasoningDetailsJson = serializeReasoningDetails();
            super.finish();
        }

        private static final class ReasoningDetailPart{
            private final LinkedHashMap<String, JsonValue> fields = new LinkedHashMap<>();
            private final StringBuilder textBuf = new StringBuilder();
            private final StringBuilder summaryBuf = new StringBuilder();
            private final StringBuilder dataBuf = new StringBuilder();
            private boolean hasTextField, hasSummaryField, hasDataField;

            ReasoningDetailPart(JsonValue initial){
                merge(initial);
            }

            void merge(JsonValue entry){
                for(JsonValue child = entry.child; child != null; child = child.next){
                    String name = child.name;
                    if(name == null) continue;
                    if("text".equals(name) && child.isString()){
                        hasTextField = true;
                        textBuf.append(child.asString());
                    }else if("summary".equals(name) && child.isString()){
                        hasSummaryField = true;
                        summaryBuf.append(child.asString());
                    }else if("data".equals(name) && child.isString()){
                        hasDataField = true;
                        dataBuf.append(child.asString());
                    }else{
                        fields.put(name, child);
                    }
                }
            }

            String toJson(){
                StringBuilder sb = new StringBuilder("{");
                boolean first = true;
                for(Map.Entry<String, JsonValue> e : fields.entrySet()){
                    if(!first) sb.append(',');
                    first = false;
                    OpenAIJson.quote(sb, e.getKey());
                    sb.append(':').append(json(e.getValue()));
                }
                if(hasTextField){
                    if(!first) sb.append(',');
                    first = false;
                    sb.append("\"text\":");
                    OpenAIJson.quote(sb, textBuf.toString());
                }
                if(hasSummaryField){
                    if(!first) sb.append(',');
                    first = false;
                    sb.append("\"summary\":");
                    OpenAIJson.quote(sb, summaryBuf.toString());
                }
                if(hasDataField){
                    if(!first) sb.append(',');
                    sb.append("\"data\":");
                    OpenAIJson.quote(sb, dataBuf.toString());
                }
                return sb.append('}').toString();
            }
        }
    }
}
