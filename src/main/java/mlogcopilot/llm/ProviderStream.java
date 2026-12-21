package mlogcopilot.llm;

import arc.util.serialization.JsonValue;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;

import static mlogcopilot.llm.JsonSupport.*;

/** One network exchange. Text streams immediately, calls only after a complete response. */
abstract class ProviderStream implements SseHttpClient.EventConsumer{
    final LlmEventListener listener;
    final TreeMap<Integer, PartialCall> calls = new TreeMap<>();
    final StringBuilder chatContext = new StringBuilder();
    final List<String> turnResponseContext = new ArrayList<>();
    String reasoningDetailsJson = "";
    boolean complete;
    boolean hasText;

    ProviderStream(LlmEventListener listener){
        this.listener = listener;
    }

    @Override
    public boolean completed(){
        return complete;
    }

    @Override
    public void accept(String event, String data){
        if(complete || data == null || data.trim().isEmpty()) return;
        if("[DONE]".equals(data.trim())){
            complete = true;
            return;
        }
        JsonValue root;
        try{
            root = parse(data);
        }catch(RuntimeException invalid){
            throw new IllegalStateException("Invalid JSON from provider");
        }
        if(root == null || !root.isObject()) throw new IllegalStateException("Expected a provider event object");
        JsonValue error = child(root, "error");
        String type = string(root, "type", event);
        if("error".equals(type) || "error".equals(event) || (error != null && !error.isNull())){
            throw new IllegalStateException(errorMessage(root, "Provider stream failed"));
        }
        receive(type, root);
    }

    abstract void receive(String type, JsonValue root);

    void text(String value){
        if(value.isEmpty()) return;
        hasText = true;
        listener.onEvent(LlmEvent.text(value));
    }

    void emitUsage(JsonValue usage){
        if(usage == null || !usage.isObject()) return;
        int prompt = intField(usage, "prompt_tokens", intField(usage, "input_tokens", 0));
        int completion = intField(usage, "completion_tokens", intField(usage, "output_tokens", 0));
        int total = intField(usage, "total_tokens", prompt + completion);
        int cached = 0;
        JsonValue promptDetails = child(usage, "prompt_tokens_details");
        if(promptDetails != null && promptDetails.isObject()){
            cached = intField(promptDetails, "cached_tokens", 0);
        }
        if(cached == 0){
            JsonValue inputDetails = child(usage, "input_tokens_details");
            if(inputDetails != null && inputDetails.isObject()){
                cached = intField(inputDetails, "cached_tokens", 0);
            }
        }
        if(cached == 0){
            cached = intField(usage, "prompt_cache_hit_tokens", intField(usage, "cache_read_input_tokens", 0));
        }
        if(prompt > 0 || completion > 0 || total > 0){
            listener.onEvent(LlmEvent.usage(prompt, completion, cached, total));
        }
    }

    private static int intField(JsonValue obj, String key, int fallback){
        JsonValue v = child(obj, key);
        return v != null && v.isNumber() ? v.asInt() : fallback;
    }

    PartialCall call(int index){
        if(index < 0) throw new IllegalStateException("Invalid tool call index");
        PartialCall call = calls.get(index);
        if(call == null){
            if(calls.size() >= 64) throw new IllegalStateException("Too many tool calls in one response");
            calls.put(index, call = new PartialCall());
        }
        return call;
    }

    void finish(){
        if(!complete) throw new IllegalStateException("Provider stream ended before completion");
        if(!hasText && calls.isEmpty()) throw new IllegalStateException("Provider returned no text or tool calls");
        Set<String> ids = new HashSet<>();
        for(PartialCall call : calls.values()){
            if(call.id.isEmpty() || call.name.trim().isEmpty() || !ids.add(call.id)){
                throw new IllegalStateException("Missing tool name or invalid tool call ID");
            }
        }
        String fullChatContext = chatContext.toString();
        String fullReasoningDetails = reasoningDetailsJson == null ? "" : reasoningDetailsJson;
        String context = fullChatContext;
        String details = fullReasoningDetails;
        for(PartialCall call : calls.values()){
            listener.onEvent(LlmEvent.toolCall(call.id, call.name, call.arguments.toString(), context, details, call.extraJson, call.context));
            context = "";
            details = "";
        }
        listener.onEvent(LlmEvent.done(fullChatContext, fullReasoningDetails, turnResponseContext));
    }

    static String errorMessage(JsonValue root, String fallback){
        JsonValue error = child(root, "error");
        String message = string(error, "message", string(root, "message", string(root, "error", fallback)));
        String code = string(error, "code", string(root, "code"));
        String detail = code.isEmpty() ? message : code + " · " + message;
        return detail.substring(0, Math.min(detail.length(), 512));
    }

    static final class PartialCall{
        String id = "", name = "", extraJson = "";
        final StringBuilder arguments = new StringBuilder();
        final List<String> context = new ArrayList<>();

        void arguments(JsonValue source, boolean replace){
            JsonValue args = child(source, "arguments");
            if(args == null || args.isNull()) return;
            String value = args.isObject() ? json(args) : args.asString();
            if(value.isEmpty()) return;
            if(replace) arguments.setLength(0);
            arguments.append(value);
        }
    }
}
