package mlogcopilot.mlog;

import arc.util.serialization.JsonValue;
import mindustry.logic.LAccess;
import mindustry.logic.LExecutor;
import mindustry.logic.LogicOp;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static mlogcopilot.llm.JsonSupport.array;
import static mlogcopilot.llm.JsonSupport.object;
import static mlogcopilot.llm.JsonSupport.put;

public final class MlogKnowledgeBase{
    public final String gameVersion;
    public final int maxInstructions;
    public final List<String> operations;
    public final List<String> accesses;
    public final Set<String> privilegedInstructions;

    private MlogKnowledgeBase(String gameVersion, int maxInstructions, List<String> operations, List<String> accesses, Set<String> privilegedInstructions){
        this.gameVersion = gameVersion;
        this.maxInstructions = maxInstructions;
        this.operations = Collections.unmodifiableList(new ArrayList<String>(operations));
        this.accesses = Collections.unmodifiableList(new ArrayList<String>(accesses));
        this.privilegedInstructions = Collections.unmodifiableSet(new LinkedHashSet<String>(privilegedInstructions));
    }

    public static MlogKnowledgeBase generate(){
        List<String> operations = new ArrayList<String>();
        for(LogicOp operation : LogicOp.all) operations.add(operation.name() + "=" + operation.symbol);
        List<String> accesses = new ArrayList<String>();
        for(LAccess access : LAccess.all) accesses.add(access.name());
        Set<String> privileged = new LinkedHashSet<String>();
        Collections.addAll(privileged, "query", "getblock", "setblock", "spawn", "bullet", "status", "weathersense",
            "weatherset", "spawnwave", "setrule", "message", "cutscene", "effect", "explosion", "fetch", "sync",
            "clientdata", "getflag", "setflag", "setprop", "playsound", "playmusic", "setmarker", "makemarker", "localeprint");
        return new MlogKnowledgeBase("v" + mindustry.core.Version.buildString(), LExecutor.maxInstructions, operations, accesses, privileged);
    }

    public JsonValue toJson(){
        JsonValue root = object();
        put(root, "mindustryVersion", gameVersion);
        put(root, "maxLabels", MlogValidator.MAX_LABELS);
        put(root, "maxSourceBytes", MlogValidator.MAX_SOURCE_BYTES);
        put(root, "maxInstructions", maxInstructions);
        JsonValue ops = array();
        for(String operation : operations) ops.addChild(new JsonValue(operation));
        root.addChild("LogicOp", ops);
        JsonValue access = array();
        for(String value : accesses) access.addChild(new JsonValue(value));
        root.addChild("LAccess", access);
        JsonValue privileged = array();
        for(String value : privilegedInstructions) privileged.addChild(new JsonValue(value));
        root.addChild("privilegedInstructions", privileged);
        return root;
    }
}
