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
        USAGE,
        DONE,
        ERROR
    }

    public final Type type;
    public final String text;
    public final String id;
    public final String name;
    public final String arguments;
    public final int promptTokens;
    public final int completionTokens;
    public final int cachedTokens;
    public final int totalTokens;

    // Opaque continuation data, scoped to the provider and kept out of activity logs.
    final String chatContext;
    final String reasoningDetailsJson;
    final String toolExtraJson;
    final List<String> responseContext;

    private LlmEvent(Type type, String text, String id, String name, String arguments){
        this(type, text, id, name, arguments, "", "", "", Collections.<String>emptyList(), 0, 0, 0, 0);
    }

    private LlmEvent(Type type, String text, String id, String name, String arguments,
                     String chatContext, String reasoningDetailsJson, String toolExtraJson, List<String> responseContext,
                     int promptTokens, int completionTokens, int cachedTokens, int totalTokens){
        this.type = type;
        this.text = text == null ? "" : text;
        this.id = id == null ? "" : id;
        this.name = name == null ? "" : name;
        this.arguments = arguments == null ? "" : arguments;
        this.chatContext = chatContext == null ? "" : chatContext;
        this.reasoningDetailsJson = reasoningDetailsJson == null ? "" : reasoningDetailsJson;
        this.toolExtraJson = toolExtraJson == null ? "" : toolExtraJson;
        this.responseContext = (responseContext == null || responseContext.isEmpty())
            ? Collections.<String>emptyList()
            : Collections.unmodifiableList(new ArrayList<>(responseContext));
        this.promptTokens = Math.max(0, promptTokens);
        this.completionTokens = Math.max(0, completionTokens);
        this.cachedTokens = Math.max(0, cachedTokens);
        this.totalTokens = Math.max(0, totalTokens);
    }

    /** Counts private continuation fields without exposing them to the UI. */
    public int continuationLength(){
        int count = chatContext.length() + reasoningDetailsJson.length() + toolExtraJson.length();
        for(String item : responseContext) count += item.length();
        return count;
    }

    public String reasoningContent(){
        return chatContext;
    }

    public String reasoningDetailsJson(){
        return reasoningDetailsJson;
    }

    public String toolExtraJson(){
        return toolExtraJson;
    }

    public List<String> responseReasoningItems(){
        return responseContext;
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
        return toolCall(id, name, arguments, chatContext, "", "", responseContext);
    }

    static LlmEvent toolCall(String id, String name, String arguments,
                             String chatContext, String reasoningDetailsJson, String toolExtraJson,
                             List<String> responseContext){
        return new LlmEvent(Type.TOOL_CALL, "", id, name, arguments,
            chatContext, reasoningDetailsJson, toolExtraJson, responseContext, 0, 0, 0, 0);
    }

    public static LlmEvent toolResult(String id, String result){
        return new LlmEvent(Type.TOOL_RESULT, result, id, "", "");
    }

    public static LlmEvent progress(String value){
        return new LlmEvent(Type.PROGRESS, value, "", "", "");
    }

    public static LlmEvent usage(int promptTokens, int completionTokens, int cachedTokens, int totalTokens){
        return new LlmEvent(Type.USAGE, "", "", "", "", "", "", "", Collections.<String>emptyList(),
            promptTokens, completionTokens, cachedTokens, totalTokens);
    }

    public static LlmEvent done(){
        return new LlmEvent(Type.DONE, "", "", "", "");
    }

    static LlmEvent done(String chatContext, String reasoningDetailsJson, List<String> responseContext){
        return new LlmEvent(Type.DONE, "", "", "", "",
            chatContext, reasoningDetailsJson, "", responseContext, 0, 0, 0, 0);
    }

    public static LlmEvent error(String value){
        return new LlmEvent(Type.ERROR, value, "", "", "");
    }
}
