package mlogcopilot.game;

import arc.util.serialization.JsonValue;
import mlogcopilot.llm.JsonSupport;
import mlogcopilot.mlog.MlogKnowledgeBase;

import java.util.ArrayList;
import java.util.List;

public final class BuiltinGameTools{
    private BuiltinGameTools(){
    }

    public static List<GameTool> all(){
        List<GameTool> tools = new ArrayList<GameTool>();
        tools.add(new SimpleTool("get_game_context", "Read the bounded current game context and focused processor.", schema(), (snapshot, args) -> context(snapshot)));
        tools.add(new SimpleTool("get_rules", "Read current rules relevant to logic processors.", schema(), (snapshot, args) -> rules(snapshot)));
        tools.add(new SimpleTool("inspect_tile", "Inspect one captured tile by x and y.", coordinates(), (snapshot, args) -> tile(snapshot, args)));
        tools.add(new SimpleTool("inspect_region", "Inspect a bounded rectangle from the captured tile snapshot.", region(), (snapshot, args) -> region(snapshot, args)));
        tools.add(new SimpleTool("list_buildings", "List captured buildings with bounded summaries.", schema(), (snapshot, args) -> buildings(snapshot)));
        tools.add(new SimpleTool("inspect_processor", "Inspect the focused logic processor, code hash, links, and instruction count.", schema(), (snapshot, args) -> processor(snapshot)));
        tools.add(new SimpleTool("list_processors", "List captured logic processors sorted by position.", schema(), (snapshot, args) -> processors(snapshot)));
        tools.add(new SimpleTool("count_units", "Count captured units by team and type.", schema(), (snapshot, args) -> countUnits(snapshot)));
        tools.add(new SimpleTool("list_units", "List captured units with bounded summaries.", schema(), (snapshot, args) -> units(snapshot)));
        tools.add(new SimpleTool("list_content", "List content names known by the current Mindustry runtime.", schema(), (snapshot, args) -> content(snapshot)));
        tools.add(new SimpleTool("get_mlog_reference", "Read the generated v159.7 Mlog instruction reference.", schema(), (snapshot, args) -> MlogKnowledgeBase.generate().toJson()));
        return tools;
    }

    private static JsonValue schema(){
        JsonValue value = JsonSupport.object();
        JsonSupport.put(value, "type", "object");
        JsonSupport.put(value, "properties", JsonSupport.object());
        return value;
    }

    private static JsonValue coordinates(){
        JsonValue value = schema();
        JsonValue properties = value.get("properties");
        JsonValue x = JsonSupport.object(); JsonSupport.put(x, "type", "integer");
        JsonValue y = JsonSupport.object(); JsonSupport.put(y, "type", "integer");
        properties.addChild("x", x); properties.addChild("y", y);
        return value;
    }

    private static JsonValue region(){
        JsonValue value = coordinates();
        JsonValue properties = value.get("properties");
        JsonValue x2 = JsonSupport.object(); JsonSupport.put(x2, "type", "integer");
        JsonValue y2 = JsonSupport.object(); JsonSupport.put(y2, "type", "integer");
        properties.addChild("x2", x2); properties.addChild("y2", y2);
        return value;
    }

    private static JsonValue context(GameSnapshot snapshot){
        JsonValue value = JsonSupport.object();
        JsonSupport.put(value, "width", snapshot.width);
        JsonSupport.put(value, "height", snapshot.height);
        JsonSupport.put(value, "editor", snapshot.editor);
        JsonSupport.put(value, "multiplayer", snapshot.multiplayer);
        JsonSupport.put(value, "processors", snapshot.processors.size());
        JsonSupport.put(value, "buildings", snapshot.buildings.size());
        JsonSupport.put(value, "units", snapshot.units.size());
        if(snapshot.focusedProcessor != null) value.addChild("focusedProcessor", processorJson(snapshot.focusedProcessor));
        return value;
    }

    private static JsonValue rules(GameSnapshot snapshot){
        JsonValue value = JsonSupport.object();
        JsonSupport.put(value, "editor", snapshot.editor);
        JsonSupport.put(value, "multiplayer", snapshot.multiplayer);
        JsonSupport.put(value, "allowEditWorldProcessors", snapshot.allowEditWorldProcessors);
        JsonSupport.put(value, "allowLogicData", snapshot.allowLogicData);
        return value;
    }

    private static JsonValue tile(GameSnapshot snapshot, JsonValue args){
        int x = args == null ? 0 : args.getInt("x", 0);
        int y = args == null ? 0 : args.getInt("y", 0);
        TileSnapshot tile = snapshot.tile(x, y);
        if(tile == null) return ToolResult.error("Tile is outside the captured snapshot").data;
        return tileJson(tile);
    }

    private static JsonValue region(GameSnapshot snapshot, JsonValue args){
        int x1 = args == null ? 0 : args.getInt("x", 0);
        int y1 = args == null ? 0 : args.getInt("y", 0);
        int x2 = args == null ? x1 : args.getInt("x2", x1);
        int y2 = args == null ? y1 : args.getInt("y2", y1);
        int minX = Math.min(x1, x2), maxX = Math.max(x1, x2), minY = Math.min(y1, y2), maxY = Math.max(y1, y2);
        JsonValue result = JsonSupport.object();
        JsonValue values = JsonSupport.array();
        int count = 0;
        for(int x = minX; x <= maxX && count < 256; x++){
            for(int y = minY; y <= maxY && count < 256; y++){
                TileSnapshot tile = snapshot.tile(x, y);
                if(tile != null){ values.addChild(tileJson(tile)); count++; }
            }
        }
        result.addChild("tiles", values);
        JsonSupport.put(result, "truncated", count >= 256 || (maxX - minX + 1L) * (maxY - minY + 1L) > 256);
        return result;
    }

    private static JsonValue buildings(GameSnapshot snapshot){
        JsonValue result = JsonSupport.object();
        JsonValue values = JsonSupport.array();
        for(BuildingSnapshot building : snapshot.buildings) values.addChild(buildingJson(building));
        result.addChild("buildings", values);
        return result;
    }

    private static JsonValue processor(GameSnapshot snapshot){
        if(snapshot.focusedProcessor == null) return ToolResult.error("No focused processor").data;
        return processorJson(snapshot.focusedProcessor);
    }

    private static JsonValue processors(GameSnapshot snapshot){
        JsonValue result = JsonSupport.object();
        JsonValue values = JsonSupport.array();
        for(ProcessorSnapshot processor : snapshot.processors) values.addChild(processorJson(processor));
        result.addChild("processors", values);
        return result;
    }

    private static JsonValue countUnits(GameSnapshot snapshot){
        JsonValue result = JsonSupport.object();
        JsonSupport.put(result, "count", snapshot.units.size());
        return result;
    }

    private static JsonValue units(GameSnapshot snapshot){
        JsonValue result = JsonSupport.object();
        JsonValue values = JsonSupport.array();
        for(UnitSnapshot unit : snapshot.units){
            JsonValue value = JsonSupport.object();
            JsonSupport.put(value, "id", unit.id); JsonSupport.put(value, "type", unit.type); JsonSupport.put(value, "team", unit.team);
            JsonSupport.put(value, "x", unit.x); JsonSupport.put(value, "y", unit.y); JsonSupport.put(value, "health", unit.health);
            values.addChild(value);
        }
        result.addChild("units", values);
        return result;
    }

    private static JsonValue content(GameSnapshot snapshot){
        JsonValue result = JsonSupport.object();
        JsonValue values = JsonSupport.array();
        for(String value : snapshot.content) values.addChild(new JsonValue(value));
        result.addChild("content", values);
        return result;
    }

    private static JsonValue tileJson(TileSnapshot tile){
        JsonValue value = JsonSupport.object();
        JsonSupport.put(value, "x", tile.x); JsonSupport.put(value, "y", tile.y); JsonSupport.put(value, "floor", tile.floor);
        JsonSupport.put(value, "overlay", tile.overlay); JsonSupport.put(value, "block", tile.block); JsonSupport.put(value, "team", tile.team);
        if(tile.building != null) value.addChild("building", buildingJson(tile.building));
        return value;
    }

    private static JsonValue buildingJson(BuildingSnapshot building){
        JsonValue value = JsonSupport.object();
        JsonSupport.put(value, "id", building.id); JsonSupport.put(value, "x", building.x); JsonSupport.put(value, "y", building.y);
        JsonSupport.put(value, "block", building.block); JsonSupport.put(value, "team", building.team); JsonSupport.put(value, "health", building.health);
        JsonSupport.put(value, "maxHealth", building.maxHealth); JsonSupport.put(value, "enabled", building.enabled); JsonSupport.put(value, "configuration", building.configuration);
        return value;
    }

    private static JsonValue processorJson(ProcessorSnapshot processor){
        JsonValue value = JsonSupport.object();
        JsonSupport.put(value, "id", processor.id); JsonSupport.put(value, "x", processor.x); JsonSupport.put(value, "y", processor.y);
        JsonSupport.put(value, "block", processor.block); JsonSupport.put(value, "privileged", processor.privileged); JsonSupport.put(value, "code", processor.code);
        JsonSupport.put(value, "codeHash", processor.codeHash); JsonSupport.put(value, "instructionCount", processor.instructionCount); JsonSupport.put(value, "running", processor.running);
        JsonValue links = JsonSupport.array();
        for(LogicLinkSnapshot link : processor.links){
            JsonValue item = JsonSupport.object(); JsonSupport.put(item, "index", link.index); JsonSupport.put(item, "x", link.x); JsonSupport.put(item, "y", link.y);
            JsonSupport.put(item, "name", link.name); JsonSupport.put(item, "targetBlock", link.targetBlock); JsonSupport.put(item, "targetTeam", link.targetTeam); JsonSupport.put(item, "valid", link.valid);
            links.addChild(item);
        }
        value.addChild("links", links);
        JsonSupport.put(value, "linksValue", processor.linkValue);
        return value;
    }

    private interface Executor{
        JsonValue execute(GameSnapshot snapshot, JsonValue args);
    }

    private static final class SimpleTool implements GameTool{
        private final String name;
        private final String description;
        private final JsonValue schema;
        private final Executor executor;

        private SimpleTool(String name, String description, JsonValue schema, Executor executor){
            this.name = name; this.description = description; this.schema = schema; this.executor = executor;
        }

        @Override public String name(){ return name; }
        @Override public String description(){ return description; }
        @Override public JsonValue schema(){ return schema; }
        @Override public ToolResult execute(GameSnapshot snapshot, JsonValue arguments){
            try{ return ToolResult.ok(executor.execute(snapshot == null ? GameSnapshot.empty() : snapshot, arguments)); }
            catch(Throwable error){ return ToolResult.error(error.getMessage()); }
        }
    }
}
