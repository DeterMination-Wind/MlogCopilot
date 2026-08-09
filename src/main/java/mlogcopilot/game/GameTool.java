package mlogcopilot.game;

import arc.util.serialization.JsonValue;

public interface GameTool{
    String name();
    String description();
    JsonValue schema();
    ToolResult execute(GameSnapshot snapshot, JsonValue arguments);
}
