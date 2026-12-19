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
        String context = chatContext.toString();
        for(PartialCall call : calls.values()){
            listener.onEvent(LlmEvent.toolCall(call.id, call.name, call.arguments.toString(), context, call.context));
            context = "";
        }
        listener.onEvent(LlmEvent.done());
    }

    static String errorMessage(JsonValue root, String fallback){
        JsonValue error = child(root, "error");
        String message = string(error, "message", string(root, "message", string(root, "error", fallback)));
        String code = string(error, "code", string(root, "code"));
        String detail = code.isEmpty() ? message : code + " · " + message;
        return detail.substring(0, Math.min(detail.length(), 512));
    }

    static final class PartialCall{
        String id = "", name = "";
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
