package mlogcopilot.llm;

import arc.util.serialization.JsonValue;
import arc.util.serialization.JsonWriter;

public final class LlmToolDefinition{
    public final String name;
    public final String description;
    public final String parametersJson;

    public LlmToolDefinition(String name, String description, String parametersJson){
        this.name = name == null ? "" : name;
        this.description = description == null ? "" : description;
        this.parametersJson = parametersJson == null ? "{}" : parametersJson;
    }

    public static LlmToolDefinition fromSchema(String name, String description, JsonValue schema){
        String json = schema == null ? "{}" : schema.toJson(JsonWriter.OutputType.json);
        return new LlmToolDefinition(name, description, json);
    }
}
