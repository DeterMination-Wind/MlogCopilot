package mlogcopilot.llm;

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

    private LlmEvent(Type type, String text, String id, String name, String arguments){
        this.type = type;
        this.text = text == null ? "" : text;
        this.id = id == null ? "" : id;
        this.name = name == null ? "" : name;
        this.arguments = arguments == null ? "" : arguments;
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
