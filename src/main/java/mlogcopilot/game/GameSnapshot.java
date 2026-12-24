package mlogcopilot.game;

import arc.struct.Seq;
import mindustry.Vars;
import mindustry.ctype.MappableContent;
import mindustry.ctype.UnlockableContent;
import mindustry.game.Rules;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.world.Tile;
import mindustry.world.blocks.logic.LogicBlock;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class GameSnapshot{
    public static final int MAX_BUILDINGS = 500;
    public static final int MAX_UNITS = 500;
    public static final int MAX_TILES = 10000;

    public final int width;
    public final int height;
    public final boolean editor;
    public final boolean multiplayer;
    public final boolean allowEditWorldProcessors;
    public final boolean allowLogicData;
    public final boolean logicUnitControl;
    public final boolean logicUnitBuild;
    public final boolean logicUnitDeconstruct;
    public final boolean disableWorldProcessors;
    public final boolean worldProcessorPlayerLink;
    public final Map<String, TileSnapshot> tiles;
    public final List<BuildingSnapshot> buildings;
    public final List<ProcessorSnapshot> processors;
    public final List<UnitSnapshot> units;
    public final ProcessorSnapshot focusedProcessor;
    public final List<ContentSnapshot> content;

    GameSnapshot(int width, int height, boolean editor, boolean multiplayer,
                 boolean allowEditWorldProcessors, boolean allowLogicData,
                 boolean logicUnitControl, boolean logicUnitBuild, boolean logicUnitDeconstruct,
                 boolean disableWorldProcessors, boolean worldProcessorPlayerLink,
                 Map<String, TileSnapshot> tiles, List<BuildingSnapshot> buildings,
                 List<ProcessorSnapshot> processors, List<UnitSnapshot> units,
                 ProcessorSnapshot focusedProcessor, List<ContentSnapshot> content){
        this.width = width;
        this.height = height;
        this.editor = editor;
        this.multiplayer = multiplayer;
        this.allowEditWorldProcessors = allowEditWorldProcessors;
        this.allowLogicData = allowLogicData;
        this.logicUnitControl = logicUnitControl;
        this.logicUnitBuild = logicUnitBuild;
        this.logicUnitDeconstruct = logicUnitDeconstruct;
        this.disableWorldProcessors = disableWorldProcessors;
        this.worldProcessorPlayerLink = worldProcessorPlayerLink;
        this.tiles = Collections.unmodifiableMap(tiles);
        this.buildings = Collections.unmodifiableList(buildings);
        this.processors = Collections.unmodifiableList(processors);
        this.units = Collections.unmodifiableList(units);
        this.focusedProcessor = focusedProcessor;
        this.content = Collections.unmodifiableList(content);
    }

    public static GameSnapshot empty(){
        return new GameSnapshot(0, 0, false, false, false, false,
            true, true, false, false, true,
            new LinkedHashMap<String, TileSnapshot>(), new ArrayList<BuildingSnapshot>(),
            new ArrayList<ProcessorSnapshot>(), new ArrayList<UnitSnapshot>(), null,
            new ArrayList<ContentSnapshot>());
    }

    public static GameSnapshot capture(LogicBlock.LogicBuild focus){
        if(Vars.world == null) return empty();
        Rules rules = Vars.state == null ? null : Vars.state.rules;
        int width = Vars.world.width();
        int height = Vars.world.height();
        Map<String, TileSnapshot> tiles = new LinkedHashMap<String, TileSnapshot>();
        Map<Building, BuildingSnapshot> cache = new IdentityHashMap<>();
        int minX = 0, minY = 0, maxX = width - 1, maxY = height - 1;
        if(width > 0 && height > 0 && ((long)width * (long)height) > MAX_TILES){
            int centerX = focus == null ? width / 2 : focus.tileX();
            int centerY = focus == null ? height / 2 : focus.tileY();
            minX = Math.max(0, centerX - 32);
            minY = Math.max(0, centerY - 32);
            maxX = Math.min(width - 1, centerX + 32);
            maxY = Math.min(height - 1, centerY + 32);
        }
        for(int x = minX; x <= maxX; x++){
            for(int y = minY; y <= maxY; y++){
                Tile tile = Vars.world.tile(x, y);
                if(tile == null) continue;
                BuildingSnapshot building = tile.build == null ? null : building(tile.build, cache);
                String block = tile.block() == null ? "" : tile.block().name;
                String team = tile.team() == null ? "" : tile.team().name;
                tiles.put(key(x, y), new TileSnapshot(x, y, tile.floor() == null ? "" : tile.floor().name, tile.overlay() == null ? "" : tile.overlay().name, block, team, building));
            }
        }

        List<BuildingSnapshot> buildings = new ArrayList<BuildingSnapshot>();
        List<ProcessorSnapshot> processors = new ArrayList<ProcessorSnapshot>();
        ProcessorSnapshot focused = focus == null ? null : ProcessorSnapshot.from(focus);
        if(focused != null){
            processors.add(focused);
            buildings.add(building(focus, cache));
        }
        Groups.build.each(build -> {
            if(build == focus) return;
            if(buildings.size() >= MAX_BUILDINGS) return;
            BuildingSnapshot snapshot = building(build, cache);
            buildings.add(snapshot);
            if(build instanceof LogicBlock.LogicBuild) processors.add(ProcessorSnapshot.from((LogicBlock.LogicBuild)build));
        });
        List<UnitSnapshot> units = new ArrayList<UnitSnapshot>();
        Groups.unit.each(unit -> {
            if(units.size() >= MAX_UNITS) return;
            String type = unit.type == null ? "" : unit.type.name;
            String localized = unit.type == null || unit.type.localizedName == null ? "" : unit.type.localizedName;
            units.add(new UnitSnapshot(unit.id, type, localized, unit.team == null ? "" : unit.team.name, unit.x, unit.y, unit.health));
        });
        List<ContentSnapshot> content = new ArrayList<ContentSnapshot>();
        if(Vars.content != null){
            addContent(content, Vars.content.units(), "unit");
            addContent(content, Vars.content.blocks(), "block");
            addContent(content, Vars.content.items(), "item");
            addContent(content, Vars.content.liquids(), "liquid");
        }
        Collections.sort(processors, new Comparator<ProcessorSnapshot>(){
            @Override public int compare(ProcessorSnapshot a, ProcessorSnapshot b){
                if(a.y != b.y) return a.y < b.y ? -1 : 1;
                return a.x < b.x ? -1 : (a.x > b.x ? 1 : 0);
            }
        });
        return new GameSnapshot(width, height,
            rules != null && rules.editor,
            Vars.net != null && Vars.net.active(),
            rules != null && rules.allowEditWorldProcessors,
            rules != null && rules.allowLogicData,
            rules == null || rules.logicUnitControl,
            rules == null || rules.logicUnitBuild,
            rules != null && rules.logicUnitDeconstruct,
            rules != null && rules.disableWorldProcessors,
            rules == null || rules.worldProcessorPlayerLink,
            tiles, buildings, processors, units, focused, content);
    }

    public TileSnapshot tile(int x, int y){
        return tiles.get(key(x, y));
    }

    private static String key(int x, int y){
        return x + "," + y;
    }

    private static BuildingSnapshot building(Building build, Map<Building, BuildingSnapshot> cache){
        BuildingSnapshot existing = cache.get(build);
        if(existing != null) return existing;
        // Never compress or transmit unrelated processor code, message text or custom byte arrays.
        Object config = build instanceof LogicBlock.LogicBuild ? null : build.config();
        String summary = config instanceof MappableContent content ? content.name :
            config instanceof Number || config instanceof Boolean ? config.toString() : "";
        BuildingSnapshot snapshot = new BuildingSnapshot(build.id, build.tileX(), build.tileY(), build.block == null ? "" : build.block.name, build.team == null ? "" : build.team.name, build.health, build.maxHealth, build.enabled, summary);
        cache.put(build, snapshot);
        return snapshot;
    }

    private static void addContent(List<ContentSnapshot> result, Seq<? extends MappableContent> values, String kind){
        if(values == null) return;
        for(MappableContent value : values){
            if(value == null) continue;
            String localized = value instanceof UnlockableContent u && u.localizedName != null ? u.localizedName : "";
            result.add(new ContentSnapshot(value.name, localized, kind));
        }
    }
}
