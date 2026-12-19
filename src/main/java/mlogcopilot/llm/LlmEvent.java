package mlogcopilot.llm;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class LlmEvent{
    public enum Type{
        TEXT_DELTA,
        REASONING_SUMMARY_DELTA,
        TOOL_CALL,
        TOOL_RESULT,
        PROGRESS,
        DONE,
        ERROR
    }

    public final Type type;
    public final String text;
    public final String id;
    public final String name;
    public final String arguments;

    // Opaque continuation data, scoped to the provider and kept out of activity logs.
    final String chatContext;
    final List<String> responseContext;

    private LlmEvent(Type type, String text, String id, String name, String arguments){
        this(type, text, id, name, arguments, "", Collections.emptyList());
    }

    private LlmEvent(Type type, String text, String id, String name, String arguments, String chatContext, List<String> responseContext){
        this.type = type;
        this.text = text == null ? "" : text;
        this.id = id == null ? "" : id;
        this.name = name == null ? "" : name;
        this.arguments = arguments == null ? "" : arguments;
        this.chatContext = chatContext;
        this.responseContext = responseContext.isEmpty() ? Collections.emptyList()
            : Collections.unmodifiableList(new ArrayList<>(responseContext));
    }

    /** Counts private continuation fields without exposing them to the UI. */
    public int continuationLength(){
        int count = chatContext.length();
        for(String item : responseContext) count += item.length();
        return count;
    }

    public static LlmEvent text(String value){
        return new LlmEvent(Type.TEXT_DELTA, value, "", "", "");
    }

    public static LlmEvent reasoning(String value){
        return new LlmEvent(Type.REASONING_SUMMARY_DELTA, value, "", "", "");
    }

    public static LlmEvent toolCall(String id, String name, String arguments){
        return new LlmEvent(Type.TOOL_CALL, "", id, name, arguments);
    }

    static LlmEvent toolCall(String id, String name, String arguments, String chatContext, List<String> responseContext){
        return new LlmEvent(Type.TOOL_CALL, "", id, name, arguments, chatContext, responseContext);
    }

    public static LlmEvent toolResult(String id, String result){
        return new LlmEvent(Type.TOOL_RESULT, result, id, "", "");
    }

    public static LlmEvent progress(String value){
        return new LlmEvent(Type.PROGRESS, value, "", "", "");
    }

    public static LlmEvent done(){
        return new LlmEvent(Type.DONE, "", "", "", "");
    }

    public static LlmEvent error(String value){
        return new LlmEvent(Type.ERROR, value, "", "", "");
    }
}
