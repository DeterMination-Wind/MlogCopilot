package mlogcopilot.game;

import arc.util.serialization.JsonValue;
import mlogcopilot.mlog.MlogKnowledgeBase;
import mlogcopilot.util.TextUtil;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import static mlogcopilot.llm.JsonSupport.*;

public final class BuiltinGameTools{
    private BuiltinGameTools(){
    }

    public static List<GameTool> all(){
        List<GameTool> tools = new ArrayList<>();
        tools.add(new SimpleTool("get_game_context", "Read captured map bounds, counts and focused processor summary.", schema(), BuiltinGameTools::context));
        tools.add(new SimpleTool("get_rules", "Read current rules relevant to logic processors, including unit control/build/deconstruct permissions.", schema(), BuiltinGameTools::rules));
        tools.add(new SimpleTool("inspect_tile", "Inspect one captured tile by tile coordinates.", schema("x", "y"), BuiltinGameTools::tile));
        tools.add(new SimpleTool("inspect_region", "Page captured tiles in an inclusive rectangle. Use nextOffset to continue.", schema("x", "y", "x2", "y2", "offset?"), BuiltinGameTools::region));
        tools.add(new SimpleTool("list_buildings", "Page captured buildings. Optional query matches a block name.", schema("offset?", "query?"), BuiltinGameTools::buildings));
        tools.add(new SimpleTool("inspect_processor", "Inspect focused processor (including runtime vars, counter, printBuffer, and linked memory) or another processor by id.", schema("id?", "offset?", "linkOffset?"), BuiltinGameTools::processor));
        tools.add(new SimpleTool("list_processors", "Page captured processor summaries in tile order.", schema("offset?"), BuiltinGameTools::processors));
        tools.add(new SimpleTool("count_units", "Count captured units grouped by team and type, with localized type names.", schema(), BuiltinGameTools::countUnits));
        tools.add(new SimpleTool("list_units", "Page captured units in world coordinates. Optional query matches internal or localized type name.", schema("offset?", "query?"), BuiltinGameTools::units));
        tools.add(new SimpleTool("list_content", "Search game content by internal or localized name (e.g. cyerce or 江豚), optionally paging with offset. Returns name, localizedName and kind.", schema("offset?", "query?"), BuiltinGameTools::content));
        tools.add(new SimpleTool("get_mlog_reference", "Read Mlog instruction parameter signatures, built-in variables, constants, enums, gotchas, and matching content/unit names. Optional query filters by instruction, variable, keyword, or localized content name.", schema("query?"), BuiltinGameTools::reference));
        tools.add(new SimpleTool("validate_mlog", "Check code with the game parser, assembler, instruction and storage budgets. Defaults to focused code. world only applies without a focus.", schema("code?", "world?"), MlogTools::validate));
        tools.add(new SimpleTool("analyze_mlog", "Count source operations, labels and jumps before parser truncation. Jump indices are zero based. Defaults to focused code.", schema("code?"), MlogTools::analyze));
        tools.add(new SimpleTool("check_mlog_links", "Compare read/write, printflush, drawflush and getlink operands to actual processor links. Defaults to focused code.", schema("code?"), MlogTools::links));
        tools.add(new SimpleTool("preview_mlog_patch", "Preview replacing physical lines [start,end), zero based, without writing. Supply code or use focused code. Optional baseHash guards stale sources.", schema("code?", "start", "end", "replacement", "baseHash?"), MlogTools::patch));
        tools.add(new SimpleTool("plan_module", "Find empty processors and their links in an inclusive tile rectangle. Does not modify the map.", schema("x", "y", "x2", "y2", "offset?"), BuiltinGameTools::module));
        tools.add(new SimpleTool("simulate_mlog", "Dry-run Mlog/LogicSugar in an isolated offline LExecutor sandbox (zero world side effects). ok means no runtime error only; world/unit/sensor ops are stubbed and reported as partial=true, verified=false; reachedStepCap=true means execution stopped at maxSteps. Returns printBuffer, final vars, stepsRun, skippedOps, and warnings. Optional mockVars JSON string.", schema("code?", "maxSteps?", "mockVars?", "world?"), MlogTools::simulate));
        tools.add(new SimpleTool("search_code", "Search lines in the focused processor code by case-insensitive substring and return 0-based line numbers.", schema("query"), BuiltinGameTools::searchCode));
        return tools;
    }

    // Arc JsonValue.addChild links children without maintaining the public size field.
    static void append(JsonValue parent, JsonValue child){
        int nextSize = parent.size + 1;
        parent.addChild(child);
        parent.size = nextSize;
    }

    private static JsonValue schema(String... names){
        JsonValue value = object(), properties = object(), required = array();
        put(value, "type", "object");
        put(value, "properties", properties);
        put(value, "required", required);
        put(value, "additionalProperties", false);
        for(String key : names){
            boolean optional = key.endsWith("?");
            String name = optional ? key.substring(0, key.length() - 1) : key;
            String type = switch(name){
                case "code", "replacement", "baseHash", "query", "mockVars" -> "string";
                case "world" -> "boolean";
                default -> "integer";
            };
            JsonValue field = object();
            put(field, "type", type);
            if(type.equals("integer")){
                put(field, "minimum", 0);
                put(field, "maximum", Integer.MAX_VALUE);
            }
            put(properties, name, field);
            if(!optional) append(required, new JsonValue(name));
        }
        return value;
    }

    private static void checkArguments(JsonValue schema, JsonValue args){
        if(!args.isObject()) throw new IllegalArgumentException("Expected an object");
        for(JsonValue name : schema.get("required")){
            if(!args.has(name.asString())) throw new IllegalArgumentException("Missing " + name.asString());
        }
        for(JsonValue arg : args){
            JsonValue spec = schema.get("properties").get(arg.name);
            if(spec == null) throw new IllegalArgumentException("Unknown argument " + arg.name);
            boolean valid = switch(spec.getString("type")){
                case "integer" -> arg.isNumber() && arg.asDouble() >= 0 && arg.asDouble() <= Integer.MAX_VALUE && arg.asDouble() == arg.asInt();
                case "boolean" -> arg.isBoolean();
                case "string" -> arg.isString() && arg.asString().length() <= 102400;
                default -> false;
            };
            if(!valid) throw new IllegalArgumentException("Invalid " + arg.name + ", expected " + spec.getString("type"));
        }
    }


    private static JsonValue searchCode(GameSnapshot snapshot, JsonValue args){
        ProcessorSnapshot proc = snapshot.focusedProcessor;
        if(proc == null) throw new IllegalArgumentException("No focused processor");
        String q = args.getString("query", "").trim().toLowerCase(Locale.ROOT);
        if(q.isEmpty()) throw new IllegalArgumentException("Expected non-empty query");
        String[] lines = proc.code.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        JsonValue matches = array();
        int total = 0;
        for(int i = 0; i < lines.length; i++){
            if(lines[i].toLowerCase(Locale.ROOT).contains(q)){
                total++;
                if(matches.size < 40){
                    JsonValue item = object();
                    put(item, "line", i);
                    put(item, "text", TextUtil.limit(lines[i], 160));
                    append(matches, item);
                }
            }
        }
        JsonValue out = object();
        put(out, "query", q);
        put(out, "totalMatches", total);
        put(out, "matches", matches);
        return out;
    }

    private static JsonValue context(GameSnapshot snapshot, JsonValue args){
        JsonValue value = object();
        put(value, "width", snapshot.width);
        put(value, "height", snapshot.height);
        put(value, "editor", snapshot.editor);
        put(value, "multiplayer", snapshot.multiplayer);
        put(value, "processors", snapshot.processors.size());
        put(value, "buildings", snapshot.buildings.size());
        put(value, "units", snapshot.units.size());
        put(value, "tiles", snapshot.tiles.size());
        if(!snapshot.tiles.isEmpty()){
            int x = Integer.MAX_VALUE, y = Integer.MAX_VALUE, x2 = 0, y2 = 0;
            for(TileSnapshot tile : snapshot.tiles.values()){
                x = Math.min(x, tile.x);
                y = Math.min(y, tile.y);
                x2 = Math.max(x2, tile.x);
                y2 = Math.max(y2, tile.y);
            }
            JsonValue bounds = object();
            put(bounds, "x", x);
            put(bounds, "y", y);
            put(bounds, "x2", x2);
            put(bounds, "y2", y2);
            put(value, "capturedBounds", bounds);
        }
        if(snapshot.focusedProcessor != null) put(value, "focusedProcessor", processorSummary(snapshot.focusedProcessor));
        return value;
    }

    private static JsonValue rules(GameSnapshot snapshot, JsonValue args){
        JsonValue value = object();
        put(value, "editor", snapshot.editor);
        put(value, "multiplayer", snapshot.multiplayer);
        put(value, "allowEditWorldProcessors", snapshot.allowEditWorldProcessors);
        put(value, "allowLogicData", snapshot.allowLogicData);
        put(value, "logicUnitControl", snapshot.logicUnitControl);
        put(value, "logicUnitBuild", snapshot.logicUnitBuild);
        put(value, "logicUnitDeconstruct", snapshot.logicUnitDeconstruct);
        put(value, "disableWorldProcessors", snapshot.disableWorldProcessors);
        put(value, "worldProcessorPlayerLink", snapshot.worldProcessorPlayerLink);
        return value;
    }

    private static JsonValue tile(GameSnapshot snapshot, JsonValue args){
        TileSnapshot tile = snapshot.tile(args.getInt("x"), args.getInt("y"));
        if(tile == null) throw new IllegalArgumentException("Tile is outside the captured snapshot");
        return tileJson(tile);
    }

    private static JsonValue region(GameSnapshot snapshot, JsonValue args){
        int x1 = args.getInt("x"), x2 = args.getInt("x2"), y1 = args.getInt("y"), y2 = args.getInt("y2");
        int minX = Math.min(x1, x2), maxX = Math.max(x1, x2), minY = Math.min(y1, y2), maxY = Math.max(y1, y2);
        // Iterate the finite snapshot, never the model-supplied rectangle.
        Page page = new Page(args, "tiles", 16);
        for(TileSnapshot tile : snapshot.tiles.values()){
            if(tile.x < minX || tile.x > maxX || tile.y < minY || tile.y > maxY) continue;
            if(page.include()) append(page.values, tileJson(tile));
        }
        JsonValue result = page.finish();
        double expectedArea = (double)(maxX - minX + 1L) * (double)(maxY - minY + 1L);
        put(result, "outsideSnapshot", page.count < expectedArea);
        return result;
    }

    private static boolean matches(String name, JsonValue args){
        if(name == null) return false;
        String query = args.getString("query", "").trim();
        if(query.isEmpty()) return true;
        return name.toLowerCase(Locale.ROOT).contains(query.toLowerCase(Locale.ROOT));
    }

    private static boolean matches(String name, String localizedName, JsonValue args){
        if(matches(name, args)) return true;
        String query = args.getString("query", "").trim();
        return query.isEmpty() || (localizedName != null && localizedName.toLowerCase(Locale.ROOT).contains(query.toLowerCase(Locale.ROOT)));
    }

    private static JsonValue buildings(GameSnapshot snapshot, JsonValue args){
        Page page = new Page(args, "buildings", 24);
        for(BuildingSnapshot building : snapshot.buildings){
            if(matches(building.block, args) && page.include()) append(page.values, buildingJson(building));
        }
        return page.finish();
    }

    private static JsonValue processor(GameSnapshot snapshot, JsonValue args){
        ProcessorSnapshot processor = snapshot.focusedProcessor;
        if(args.has("id")){
            int targetId = args.getInt("id");
            processor = null;
            for(ProcessorSnapshot candidate : snapshot.processors){
                if(candidate.id == targetId){ processor = candidate; break; }
            }
            if(processor == null && snapshot.focusedProcessor != null && snapshot.focusedProcessor.id == targetId){
                processor = snapshot.focusedProcessor;
            }
            if(processor == null) throw new IllegalArgumentException("Processor id " + targetId + " not found in snapshot");
        }
        if(processor == null) throw new IllegalArgumentException("No focused processor");
        JsonValue value = processorSummary(processor);
        if(!processor.runtimeVars.isEmpty() || !processor.runtimePrintBuffer.isEmpty() || !processor.linkedMemoryPreview.isEmpty()){
            JsonValue rt = object();
            put(rt, "counter", processor.runtimeCounter);
            if(!processor.runtimePrintBuffer.isEmpty()) put(rt, "printBuffer", processor.runtimePrintBuffer);
            if(!processor.runtimeVars.isEmpty()){
                JsonValue vars = object();
                for(Map.Entry<String, String> e : processor.runtimeVars.entrySet()) put(vars, e.getKey(), e.getValue());
                put(rt, "vars", vars);
            }
            if(!processor.linkedMemoryPreview.isEmpty()){
                JsonValue mem = object();
                for(Map.Entry<String, String> e : processor.linkedMemoryPreview.entrySet()) put(mem, e.getKey(), e.getValue());
                put(rt, "linkedMemory", mem);
            }
            put(value, "runtime", rt);
        }
        int offset = Math.min(args.getInt("offset", 0), processor.code.length());
        int end = Math.min(processor.code.length(), offset + 3000);
        if(end < processor.code.length() && Character.isLowSurrogate(processor.code.charAt(end))) end--;
        put(value, "code", processor.code.substring(offset, end));
        if(end < processor.code.length()) put(value, "nextOffset", end);
        JsonValue links = array();
        int start = args.getInt("linkOffset", 0);
        for(int i = start; i < processor.links.size() && links.size < 20; i++){
            LogicLinkSnapshot link = processor.links.get(i);
            JsonValue item = object();
            put(item, "index", link.index);
            put(item, "x", link.x);
            put(item, "y", link.y);
            put(item, "name", link.name);
            put(item, "targetBlock", link.targetBlock);
            put(item, "targetTeam", link.targetTeam);
            put(item, "valid", link.valid);
            append(links, item);
        }
        put(value, "links", links);
        if(start + links.size < processor.links.size()) put(value, "nextLinkOffset", start + links.size);
        return value;
    }

    private static JsonValue processors(GameSnapshot snapshot, JsonValue args){
        Page page = new Page(args, "processors", 24);
        for(ProcessorSnapshot processor : snapshot.processors){
            if(page.include()) append(page.values, processorSummary(processor));
        }
        return page.finish();
    }

    private static JsonValue countUnits(GameSnapshot snapshot, JsonValue args){
        Map<String, Map<String,Integer>> teams = new TreeMap<>();
        Map<String, String> localizedNames = new TreeMap<>();
        for(UnitSnapshot unit : snapshot.units){
            Map<String,Integer> counts = teams.get(unit.team);
            if(counts == null) teams.put(unit.team, counts = new TreeMap<>());
            counts.put(unit.type, counts.containsKey(unit.type) ? counts.get(unit.type) + 1 : 1);
            if(unit.typeLocalizedName != null && !unit.typeLocalizedName.isEmpty()){
                localizedNames.put(unit.type, unit.typeLocalizedName);
            }
        }
        JsonValue result = object(), grouped = object();
        put(result, "count", snapshot.units.size());
        for(var team : teams.entrySet()){
            JsonValue types = object();
            for(var type : team.getValue().entrySet()) put(types, type.getKey(), type.getValue().longValue());
            put(grouped, team.getKey(), types);
        }
        put(result, "byTeamAndType", grouped);
        if(!localizedNames.isEmpty()){
            JsonValue localized = object();
            for(var entry : localizedNames.entrySet()) put(localized, entry.getKey(), entry.getValue());
            put(result, "localizedNames", localized);
        }
        return result;
    }

    private static JsonValue units(GameSnapshot snapshot, JsonValue args){
        Page page = new Page(args, "units", 48);
        for(UnitSnapshot unit : snapshot.units){
            if(!matches(unit.type, unit.typeLocalizedName, args) || !page.include()) continue;
            JsonValue value = object();
            put(value, "id", unit.id);
            put(value, "type", unit.type);
            if(unit.typeLocalizedName != null && !unit.typeLocalizedName.isEmpty()){
                put(value, "typeLocalizedName", unit.typeLocalizedName);
            }
            put(value, "team", unit.team);
            put(value, "x", unit.x);
            put(value, "y", unit.y);
            put(value, "health", unit.health);
            append(page.values, value);
        }
        return page.finish();
    }

    private static JsonValue content(GameSnapshot snapshot, JsonValue args){
        Page page = new Page(args, "content", 128);
        String query = args.getString("query", "");
        for(ContentSnapshot entry : snapshot.content){
            if(entry.matches(query) && page.include()){
                JsonValue value = object();
                put(value, "name", entry.name);
                put(value, "localizedName", entry.localizedName);
                put(value, "kind", entry.kind);
                append(page.values, value);
            }
        }
        return page.finish();
    }

    private static JsonValue reference(GameSnapshot snapshot, JsonValue args){
        String query = args.getString("query", "");
        JsonValue result = MlogKnowledgeBase.generate().queryJson(query);
        if(snapshot != null && query != null && !query.trim().isEmpty()){
            JsonValue matches = array();
            for(ContentSnapshot entry : snapshot.content){
                if(!entry.matches(query)) continue;
                if(matches.size >= 16) break;
                JsonValue item = object();
                put(item, "name", entry.name);
                put(item, "localizedName", entry.localizedName);
                put(item, "kind", entry.kind);
                append(matches, item);
            }
            if(matches.size > 0) put(result, "contentMatches", matches);
        }
        return result;
    }

    private static JsonValue module(GameSnapshot snapshot, JsonValue args){
        ModulePlan plan = new ModulePlanBuilder().build(snapshot, args.getInt("x"), args.getInt("y"), args.getInt("x2"), args.getInt("y2"));
        Page page = new Page(args, "emptyProcessors", 12);
        for(ModulePlan.ModuleEntry entry : plan.entries){
            if(!page.include()) continue;
            JsonValue processor = object(), names = array();
            put(processor, "id", entry.processorId);
            put(processor, "x", entry.x);
            put(processor, "y", entry.y);
            for(String name : entry.links){
                if(names.size >= 16) break;
                append(names, new JsonValue(name));
            }
            put(processor, "links", names);
            put(processor, "linkCount", entry.links.size());
            append(page.values, processor);
        }
        JsonValue result = page.finish();
        put(result, "partialWriteRisk", plan.partialWriteRisk);
        return result;
    }

    private static JsonValue tileJson(TileSnapshot tile){
        JsonValue value = object();
        put(value, "x", tile.x);
        put(value, "y", tile.y);
        put(value, "floor", tile.floor);
        put(value, "overlay", tile.overlay);
        put(value, "block", tile.block);
        put(value, "team", tile.team);
        if(tile.building != null) put(value, "building", buildingJson(tile.building));
        return value;
    }

    private static JsonValue buildingJson(BuildingSnapshot building){
        JsonValue value = object();
        put(value, "id", building.id);
        put(value, "x", building.x);
        put(value, "y", building.y);
        put(value, "block", building.block);
        put(value, "team", building.team);
        put(value, "health", building.health);
        put(value, "maxHealth", building.maxHealth);
        put(value, "enabled", building.enabled);
        if(!building.configuration.isEmpty()) put(value, "configuration", TextUtil.limit(building.configuration, 128));
        return value;
    }

    private static JsonValue processorSummary(ProcessorSnapshot processor){
        JsonValue value = object();
        put(value, "id", processor.id);
        put(value, "x", processor.x);
        put(value, "y", processor.y);
        put(value, "block", processor.block);
        put(value, "privileged", processor.privileged);
        put(value, "codeHash", processor.codeHash);
        put(value, "codeLength", processor.code.length());
        put(value, "instructionCount", processor.instructionCount);
        put(value, "running", processor.running);
        put(value, "linksValue", processor.linkValue);
        return value;
    }

    private static final class Page{
        final int offset, size;
        final String key;
        final JsonValue values = array();
        int count;

        Page(JsonValue args, String key, int size){
            this.offset = args.getInt("offset", 0);
            this.key = key;
            this.size = size;
        }

        boolean include(){
            return count++ >= offset && values.size < size;
        }

        JsonValue finish(){
            JsonValue result = object();
            put(result, "total", count);
            put(result, key, values);
            put(result, "truncated", offset + values.size < count);
            if(offset + values.size < count) put(result, "nextOffset", offset + values.size);
            if(offset >= count && count > 0) put(result, "offsetBeyondEnd", true);
            return result;
        }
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
            this.name = name;
            this.description = description;
            this.schema = schema;
            this.executor = executor;
        }

        @Override public String name(){ return name; }
        @Override public String description(){ return description; }
        @Override public JsonValue schema(){ return schema; }
        @Override public ToolResult execute(GameSnapshot snapshot, JsonValue arguments){
            try{
                JsonValue args = arguments == null ? object() : arguments;
                checkArguments(schema, args);
                return ToolResult.ok(executor.execute(snapshot == null ? GameSnapshot.empty() : snapshot, args));
            }catch(java.util.concurrent.CancellationException cancelled){
                throw cancelled;
            }catch(RuntimeException error){
                return ToolResult.error(error.getMessage());
            }
        }
    }
}
