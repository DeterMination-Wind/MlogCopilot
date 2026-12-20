package mlogcopilot.mlog;

import arc.util.serialization.JsonValue;
import mindustry.logic.ConditionOp;
import mindustry.logic.LAccess;
import mindustry.logic.LExecutor;
import mindustry.logic.LLocate;
import mindustry.logic.LUnitControl;
import mindustry.logic.LogicOp;
import mindustry.logic.RadarSort;
import mindustry.logic.RadarTarget;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static mlogcopilot.llm.JsonSupport.array;
import static mlogcopilot.llm.JsonSupport.object;
import static mlogcopilot.llm.JsonSupport.put;

public final class MlogKnowledgeBase{
    public final String gameVersion;
    public final int maxInstructions;
    public final List<String> operations;
    public final List<String> conditions;
    public final List<String> accesses;
    public final List<String> unitControls;
    public final List<String> locateTargets;
    public final List<String> radarTargets;
    public final List<String> radarSorts;
    public final Set<String> privilegedInstructions;
    public final Map<String, String> instructionSignatures;
    public final Map<String, String> privilegedSignatures;
    public final Map<String, String> builtinVariables;
    public final Map<String, String> specialConstants;
    public final List<String> notes;

    private MlogKnowledgeBase(
        String gameVersion,
        int maxInstructions,
        List<String> operations,
        List<String> conditions,
        List<String> accesses,
        List<String> unitControls,
        List<String> locateTargets,
        List<String> radarTargets,
        List<String> radarSorts,
        Set<String> privilegedInstructions,
        Map<String, String> instructionSignatures,
        Map<String, String> privilegedSignatures,
        Map<String, String> builtinVariables,
        Map<String, String> specialConstants,
        List<String> notes
    ){
        this.gameVersion = gameVersion;
        this.maxInstructions = maxInstructions;
        this.operations = Collections.unmodifiableList(new ArrayList<>(operations));
        this.conditions = Collections.unmodifiableList(new ArrayList<>(conditions));
        this.accesses = Collections.unmodifiableList(new ArrayList<>(accesses));
        this.unitControls = Collections.unmodifiableList(new ArrayList<>(unitControls));
        this.locateTargets = Collections.unmodifiableList(new ArrayList<>(locateTargets));
        this.radarTargets = Collections.unmodifiableList(new ArrayList<>(radarTargets));
        this.radarSorts = Collections.unmodifiableList(new ArrayList<>(radarSorts));
        this.privilegedInstructions = Collections.unmodifiableSet(new LinkedHashSet<>(privilegedInstructions));
        this.instructionSignatures = Collections.unmodifiableMap(new LinkedHashMap<>(instructionSignatures));
        this.privilegedSignatures = Collections.unmodifiableMap(new LinkedHashMap<>(privilegedSignatures));
        this.builtinVariables = Collections.unmodifiableMap(new LinkedHashMap<>(builtinVariables));
        this.specialConstants = Collections.unmodifiableMap(new LinkedHashMap<>(specialConstants));
        this.notes = Collections.unmodifiableList(new ArrayList<>(notes));
    }

    public static MlogKnowledgeBase generate(){
        List<String> operations = new ArrayList<>();
        for(LogicOp operation : LogicOp.all) operations.add(operation.name() + "=" + operation.symbol);

        List<String> conditions = new ArrayList<>();
        for(ConditionOp op : ConditionOp.all) conditions.add(op.name() + "=" + op.symbol);

        List<String> accesses = new ArrayList<>();
        for(LAccess access : LAccess.all) accesses.add(access.name());

        List<String> unitControls = new ArrayList<>();
        for(LUnitControl ctrl : LUnitControl.all){
            StringBuilder sig = new StringBuilder(ctrl.name()).append('(');
            if(ctrl.params != null){
                for(int i = 0; i < ctrl.params.length; i++){
                    if(i > 0) sig.append(", ");
                    sig.append(ctrl.params[i]);
                }
            }
            unitControls.add(sig.append(')').toString());
        }

        List<String> locateTargets = new ArrayList<>();
        for(LLocate loc : LLocate.all) locateTargets.add(loc.name());

        List<String> radarTargets = new ArrayList<>();
        for(RadarTarget target : RadarTarget.all) radarTargets.add(target.name());

        List<String> radarSorts = new ArrayList<>();
        for(RadarSort sort : RadarSort.all) radarSorts.add(sort.name());

        Map<String, String> standard = standardSignatures();
        Map<String, String> privileged = worldSignatures();

        return new MlogKnowledgeBase(
            "v" + mindustry.core.Version.buildString(),
            LExecutor.maxInstructions,
            operations,
            conditions,
            accesses,
            unitControls,
            locateTargets,
            radarTargets,
            radarSorts,
            privileged.keySet(),
            standard,
            privileged,
            builtins(),
            constants(),
            gotchas()
        );
    }

    private static Map<String, String> standardSignatures(){
        Map<String, String> m = new LinkedHashMap<>();
        m.put("read", "read <result> <cell> <index>");
        m.put("write", "write <value> <cell> <index>");
        m.put("draw", "draw <clear r g b 0 0 0 | color r g b a 0 0 | col packed 0 0 0 0 0 | stroke w 0 0 0 0 0 | line x y x2 y2 0 0 | rect x y w h 0 0 | lineRect x y w h 0 0 | poly x y sides radius rot 0 | linePoly x y sides radius rot 0 | triangle x y x2 y2 x3 y3 | image x y @img size rot 0 | print x y align 0 0 0 | translate x y 0 0 0 0 | scale x y 0 0 0 0 | rotate deg 0 0 0 0 0 | reset 0 0 0 0 0 0>");
        m.put("drawflush", "drawflush <display>");
        m.put("print", "print <value>");
        m.put("printchar", "printchar <codepointOrContent>");
        m.put("format", "format <value>  (replaces {0}..{9} placeholders in print buffer)");
        m.put("printflush", "printflush <message>");
        m.put("getlink", "getlink <result> <index>  (0..@links-1; null if out of range)");
        m.put("control", "control <enabled b val 0 0 0 | shoot b x y shoot 0 | shootp b unit shoot 0 0 | config b cfg 0 0 0 | color b packed 0 0 0>");
        m.put("radar", "radar <filter1> <filter2> <filter3> <sort> <turret> <order:1|0> <result>");
        m.put("sensor", "sensor <result> <target> <@LAccess|@item|@liquid>");
        m.put("set", "set <var> <value>");
        m.put("op", "op <LogicOp> <result> <a> <b>  (unary ops ignore b, pass 0)");
        m.put("lookup", "lookup <block|unit|item|liquid|team> <result> <id>");
        m.put("packcolor", "packcolor <result> <r:0..1> <g:0..1> <b:0..1> <a:0..1>");
        m.put("unpackcolor", "unpackcolor <r> <g> <b> <a> <packed>");
        m.put("wait", "wait <seconds>  (single operand only)");
        m.put("stop", "stop  (halts processor execution until reset)");
        m.put("end", "end  (jumps back to instruction 0)");
        m.put("jump", "jump <label|index> <ConditionOp> <a> <b>  (always uses 0 0)");
        m.put("select", "select <result> <ConditionOp> <a> <b> <whenTrue> <whenFalse>");
        m.put("noop", "noop  (no operation)");
        m.put("ubind", "ubind <@unitType|unitVar>  (binds next unit in internal group order to @unit)");
        m.put("ucontrol", "ucontrol <LUnitControl> <p1> <p2> <p3> <p4> <p5>  (pad unused args with 0)");
        m.put("uradar", "uradar <filter1> <filter2> <filter3> <sort> <0> <order:1|0> <result>");
        m.put("ulocate", "ulocate <ore core true @ore outx outy found 0 | building group enemy 0 outx outy found building | spawn core true 0 outx outy found 0 | damaged core true 0 outx outy found building>");
        return m;
    }

    private static Map<String, String> worldSignatures(){
        Map<String, String> m = new LinkedHashMap<>();
        m.put("getblock", "getblock <floor|ore|block|building> <result> <x> <y>");
        m.put("setblock", "setblock <floor|ore|block> <@block> <x> <y> <@team> <rotation>");
        m.put("spawn", "spawn <@unit> <x> <y> <rotation> <@team> <result>");
        m.put("status", "status <false:apply|true:clear> <@status> <unit> <duration>");
        m.put("weathersense", "weathersense <result> <@weather>");
        m.put("weatherset", "weatherset <@weather> <state:true|false>");
        m.put("spawnwave", "spawnwave <x> <y> <natural:true|false>");
        m.put("setrule", "setrule <rule> <value> <x> <y> <w> <h>");
        m.put("message", "message <notify|announce|toast|mission> <duration> <@wait:true|false>");
        m.put("cutscene", "cutscene <pan x y speed 0 | zoom level 0 0 0 | stop 0 0 0 0>");
        m.put("effect", "effect <type> <x> <y> <sizeOrRot> <color> <data>");
        m.put("explosion", "explosion <@team> <x> <y> <radius> <damage> <air> <ground> <pierce> <effect>");
        m.put("setrate", "setrate <ipt>");
        m.put("fetch", "fetch <unit|player|core|build|unitCount|playerCount|coreCount|buildCount> <result> <@team> <index> <@block>");
        m.put("sync", "sync <var>");
        m.put("getflag", "getflag <result> <\"flag\">");
        m.put("setflag", "setflag <\"flag\"> <value:true|false>");
        m.put("setprop", "setprop <@LAccess|@item|@liquid> <target> <value>");
        m.put("playsound", "playsound <positional:true|false> <@sfx> <volume> <pitch> <panOrX> <y> <limit>");
        m.put("playmusic", "playmusic <@mus> <volume> <loop:true|false>");
        m.put("makemarker", "makemarker <type> <id> <x> <y> <replace:true|false>");
        m.put("setmarker", "setmarker <prop> <id> <p1> <p2> <p3>");
        m.put("localeprint", "localeprint <\"bundle.key\">");
        m.put("clientdata", "clientdata <channel> <value> <reliable>");
        m.put("query", "query <type> <result> <p1> <p2>");
        m.put("bullet", "bullet <type> <@team> <x> <y> <angle> <damage> <velScale> <lifeScale> <result>");
        return m;
    }

    private static Map<String, String> builtins(){
        Map<String, String> m = new LinkedHashMap<>();
        m.put("@this", "Current processor building reference");
        m.put("@thisx", "Processor tile X coordinate");
        m.put("@thisy", "Processor tile Y coordinate");
        m.put("@ipt", "Processor instructions per tick (micro=2, logic=8, hyper=25)");
        m.put("@counter", "Program counter (next instruction index; writable for computed jumps)");
        m.put("@links", "Number of valid buildings linked to this processor");
        m.put("@unit", "Currently bound unit (null if none)");
        m.put("@tick", "Current game tick (60 ticks/sec)");
        m.put("@time", "Current Unix/game time in milliseconds");
        m.put("@second", "Current real-time second (0..59)");
        m.put("@minute", "Current real-time minute (0..59)");
        m.put("@waveNumber", "Current wave number");
        m.put("@waveTime", "Seconds remaining until next wave");
        m.put("@mapw", "Map width in tiles");
        m.put("@maph", "Map height in tiles");
        m.put("@server", "true on server/host, false on remote client");
        m.put("@client", "true on client with UI");
        m.put("@clientLocale", "Client locale string (world processors)");
        m.put("@clientUnit", "Local player's current unit (world processors)");
        m.put("@clientName", "Local player's name (world processors)");
        m.put("@clientMobile", "true if local client is mobile");
        return m;
    }

    private static Map<String, String> constants(){
        Map<String, String> m = new LinkedHashMap<>();
        m.put("null", "Empty/no object reference (falsy; equals 0 in equal, distinct in strictEqual)");
        m.put("true / false", "Boolean literals (1 and 0)");
        m.put("@pi", "3.141592653589793");
        m.put("@e", "2.718281828459045");
        m.put("@degToRad", "PI / 180 (note: Mlog sin/cos/tan/angle use DEGREES)");
        m.put("@radToDeg", "180 / PI");
        m.put("@ctrlProcessor", "1 — unit controlled by a logic processor (@controlled)");
        m.put("@ctrlPlayer", "2 — unit controlled by a player (@controlled)");
        m.put("@ctrlCommand", "3 — unit controlled by RTS command (@controlled)");
        m.put("@solid / @air", "Built-in solid / air block references");
        m.put("@blockCount / @unitCount / @itemCount / @liquidCount", "Total registered content counts for lookup");
        m.put("@sharded / @crux / @derelict / @malis / @neoplasia / @blue", "Standard team constants");
        return m;
    }

    private static List<String> gotchas(){
        List<String> list = new ArrayList<>();
        list.add("ubind iterates units in internal spawn/group order (NOT spatial, NOT stable). When a unit dies mid-list, subsequent units shift positions and even a saved first-unit sentinel can become @dead. Never rely on fixed bind indices; check @unit == null and sensor @dead on both @unit and any sentinel, and claim units with a unique @flag derived from @thisx/@thisy.");
        list.add("wait takes exactly ONE operand: `wait <seconds>` (never `wait 0 0 0`).");
        list.add("Always leave a space after closing quotes in strings and prefer named labels (`loop:`) over numeric jump targets.");
        list.add("Trigonometric ops (sin, cos, tan, asin, acos, atan, angle) operate in DEGREES, not radians.");
        list.add("draw buffer caps at 256 queued commands before drawflush; print buffer caps at 400 characters before printflush.");
        list.add("ulocate always takes 9 tokens; arg 2 (<flag>) must still be a valid BlockFlag enum (e.g. core) even for ore/spawn/damaged — passing 0 produces an invalid block.");
        list.add("ucontrol and ulocate refresh the 10s unit controlTimer, whereas uradar checks control without refreshing controlTimer; radar/uradar/ulocate share a 40-tick cache.");
        list.add("Avoid bare labels at the very end of a program with no following instruction; terminate with `end` instead.");
        list.add("Backward jumps without a wait in the loop body trigger warnings; yield when polling.");
        return list;
    }

    public JsonValue toJson(){
        return toPromptJson(true);
    }

    public JsonValue toPromptJson(boolean privileged){
        JsonValue root = object();
        put(root, "mindustryVersion", gameVersion);
        put(root, "maxLabels", MlogValidator.MAX_LABELS);
        put(root, "maxSourceBytes", MlogValidator.MAX_SOURCE_BYTES);
        put(root, "maxInstructions", maxInstructions);
        putList(root, "LogicOp", operations);
        putList(root, "ConditionOp", conditions);
        putList(root, "LAccess", accesses);
        putList(root, "LUnitControl", unitControls);
        putList(root, "LLocate", locateTargets);
        putList(root, "RadarTarget", radarTargets);
        putList(root, "RadarSort", radarSorts);
        putMap(root, "instructions", instructionSignatures);
        if(privileged) putMap(root, "privilegedInstructionsDetail", privilegedSignatures);
        putList(root, "privilegedInstructions", new ArrayList<>(privilegedInstructions));
        putMap(root, "builtinVariables", builtinVariables);
        putMap(root, "specialConstants", specialConstants);
        putList(root, "notes", notes);
        return root;
    }

    public JsonValue queryJson(String query){
        String needle = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        if(needle.isEmpty()) return toJson();
        JsonValue root = object();
        put(root, "query", query.trim());
        put(root, "mindustryVersion", gameVersion);
        putFilteredMap(root, "instructions", instructionSignatures, needle);
        putFilteredMap(root, "privilegedInstructions", privilegedSignatures, needle);
        putFilteredMap(root, "builtinVariables", builtinVariables, needle);
        putFilteredMap(root, "specialConstants", specialConstants, needle);
        putFilteredList(root, "LogicOp", operations, needle);
        putFilteredList(root, "ConditionOp", conditions, needle);
        putFilteredList(root, "LAccess", accesses, needle);
        putFilteredList(root, "LUnitControl", unitControls, needle);
        putFilteredList(root, "notes", notes, needle);
        return root;
    }

    private static void putList(JsonValue parent, String key, List<String> values){
        JsonValue arr = array();
        for(String value : values){
            arr.addChild(new JsonValue(value));
            arr.size++;
        }
        parent.addChild(key, arr);
    }

    private static void putMap(JsonValue parent, String key, Map<String, String> values){
        JsonValue obj = object();
        for(Map.Entry<String, String> entry : values.entrySet()){
            put(obj, entry.getKey(), entry.getValue());
        }
        parent.addChild(key, obj);
    }

    private static void putFilteredMap(JsonValue parent, String key, Map<String, String> values, String needle){
        JsonValue obj = object();
        int count = 0;
        for(Map.Entry<String, String> entry : values.entrySet()){
            if(entry.getKey().toLowerCase(Locale.ROOT).contains(needle) || entry.getValue().toLowerCase(Locale.ROOT).contains(needle)){
                put(obj, entry.getKey(), entry.getValue());
                count++;
            }
        }
        if(count > 0) parent.addChild(key, obj);
    }

    private static void putFilteredList(JsonValue parent, String key, List<String> values, String needle){
        JsonValue arr = array();
        for(String value : values){
            if(value.toLowerCase(Locale.ROOT).contains(needle)){
                arr.addChild(new JsonValue(value));
                arr.size++;
            }
        }
        if(arr.size > 0) parent.addChild(key, arr);
    }
}
