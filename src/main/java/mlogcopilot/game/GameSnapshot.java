package mlogcopilot.game;

import arc.struct.Seq;
import mindustry.Vars;
import mindustry.game.Rules;
import mindustry.ctype.MappableContent;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import java.util.Comparator;
import java.util.IdentityHashMap;
import mindustry.world.Tile;
import mindustry.world.blocks.logic.LogicBlock;

import java.util.ArrayList;
import java.util.Collections;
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
    public final Map<String, TileSnapshot> tiles;
    public final List<BuildingSnapshot> buildings;
    public final List<ProcessorSnapshot> processors;
    public final List<UnitSnapshot> units;
    public final ProcessorSnapshot focusedProcessor;
    public final List<String> content;

    private GameSnapshot(int width, int height, boolean editor, boolean multiplayer, boolean allowEditWorldProcessors, boolean allowLogicData, Map<String, TileSnapshot> tiles, List<BuildingSnapshot> buildings, List<ProcessorSnapshot> processors, List<UnitSnapshot> units, ProcessorSnapshot focusedProcessor, List<String> content){
        this.width = width;
        this.height = height;
        this.editor = editor;
        this.multiplayer = multiplayer;
        this.allowEditWorldProcessors = allowEditWorldProcessors;
        this.allowLogicData = allowLogicData;
        this.tiles = Collections.unmodifiableMap(tiles);
        this.buildings = Collections.unmodifiableList(buildings);
        this.processors = Collections.unmodifiableList(processors);
        this.units = Collections.unmodifiableList(units);
        this.focusedProcessor = focusedProcessor;
        this.content = Collections.unmodifiableList(content);
    }

    public static GameSnapshot empty(){
        return new GameSnapshot(0, 0, false, false, false, false, new LinkedHashMap<String, TileSnapshot>(), new ArrayList<BuildingSnapshot>(), new ArrayList<ProcessorSnapshot>(), new ArrayList<UnitSnapshot>(), null, new ArrayList<String>());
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
            units.add(new UnitSnapshot(unit.id, unit.type == null ? "" : unit.type.name, unit.team == null ? "" : unit.team.name, unit.x, unit.y, unit.health));
        });
        List<String> content = new ArrayList<String>();
        if(Vars.content != null){
            content.addAll(names(Vars.content.blocks()));
            content.addAll(names(Vars.content.units()));
            content.addAll(names(Vars.content.items()));
            content.addAll(names(Vars.content.liquids()));
        }
        Collections.sort(processors, new Comparator<ProcessorSnapshot>(){
            @Override public int compare(ProcessorSnapshot a, ProcessorSnapshot b){
                if(a.y != b.y) return a.y < b.y ? -1 : 1;
                return a.x < b.x ? -1 : (a.x > b.x ? 1 : 0);
            }
        });
        return new GameSnapshot(width, height, rules != null && rules.editor, Vars.net != null && Vars.net.active(), rules != null && rules.allowEditWorldProcessors, rules != null && rules.allowLogicData, tiles, buildings, processors, units, focused, content);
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

    private static <T extends MappableContent> List<String> names(Seq<T> values){
        List<String> result = new ArrayList<String>();
        if(values != null){
            for(T value : values){
                if(value != null) result.add(value.name);
            }
        }
        return result;
    }
}
