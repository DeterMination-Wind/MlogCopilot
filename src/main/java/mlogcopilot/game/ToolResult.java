package mlogcopilot.game;

import arc.util.serialization.JsonValue;
import mlogcopilot.llm.JsonSupport;
import mlogcopilot.util.TextUtil;

public final class ToolResult{
    public final boolean success;
    public final JsonValue data;
    public final String text;
    public final boolean truncated;

    private ToolResult(boolean success, JsonValue data, String text, boolean truncated){
        this.success = success;
        this.data = data;
        this.text = text == null ? "" : text;
        this.truncated = truncated;
    }

    public static ToolResult ok(JsonValue value){
        String json = JsonSupport.json(value);
        boolean truncated = json.length() > 12000;
        if(!truncated) return new ToolResult(true, value, json, false);
        // Do not cut JSON strings in half. Keep the structured result available locally.
        JsonValue compact = JsonSupport.object();
        JsonSupport.put(compact, "truncated", true);
        JsonSupport.put(compact, "fullLength", json.length());
        JsonSupport.put(compact, "hint", "Result was truncated. Narrow with query, offset, or line ranges (startLine/endLine).");
        JsonSupport.put(compact, "preview", TextUtil.limit(json, 5000));
        return new ToolResult(true, value, JsonSupport.json(compact), true);
    }

    public static ToolResult error(String message){
        JsonValue value = JsonSupport.object();
        JsonSupport.put(value, "error", TextUtil.limit(message, 1000));
        return new ToolResult(false, value, JsonSupport.json(value), false);
    }
}
