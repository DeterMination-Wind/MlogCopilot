package mlogcopilot.game;

import arc.util.serialization.JsonValue;
import mlogcopilot.llm.LlmToolDefinition;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class GameToolRegistry{
    private final Map<String, GameTool> tools = new LinkedHashMap<String, GameTool>();

    public GameToolRegistry(){
        registerAll(BuiltinGameTools.all());
    }

    public void register(GameTool tool){
        if(tool != null && tool.name() != null && tool.name().length() > 0) tools.put(tool.name(), tool);
    }

    public void registerAll(List<GameTool> values){
        if(values != null) for(GameTool tool : values) register(tool);
    }

    public GameTool get(String name){
        return tools.get(name);
    }

    public ToolResult execute(String name, GameSnapshot snapshot, JsonValue arguments){
        GameTool tool = get(name);
        return tool == null ? ToolResult.error("Unknown tool: " + name) : tool.execute(snapshot, arguments);
    }

    public List<GameTool> all(){
        return Collections.unmodifiableList(new ArrayList<GameTool>(tools.values()));
    }

    public List<LlmToolDefinition> definitions(){
        List<LlmToolDefinition> result = new ArrayList<LlmToolDefinition>();
        for(GameTool tool : tools.values()) result.add(LlmToolDefinition.fromSchema(tool.name(), tool.description(), tool.schema()));
        return result;
    }
}
