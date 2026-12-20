package mlogcopilot.game;

import mindustry.Vars;
import mindustry.logic.LVar;
import mindustry.world.blocks.logic.LogicBlock;
import mindustry.world.blocks.logic.LogicBlock.LogicLink;
import mindustry.world.blocks.logic.MemoryBlock;
import mlogcopilot.util.TextUtil;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class ProcessorSnapshot{
    public final int id;
    public final int x;
    public final int y;
    public final String block;
    public final boolean privileged;
    public final String code;
    public final String codeHash;
    public final List<LogicLinkSnapshot> links;
    public final int linkValue;
    public final int instructionCount;
    public final boolean running;
    public final int runtimeCounter;
    public final String runtimePrintBuffer;
    public final Map<String, String> runtimeVars;
    public final Map<String, String> linkedMemoryPreview;

    private ProcessorSnapshot(int id, int x, int y, String block, boolean privileged, String code, String codeHash,
                              List<LogicLinkSnapshot> links, int linkValue, int instructionCount, boolean running,
                              int runtimeCounter, String runtimePrintBuffer,
                              Map<String, String> runtimeVars, Map<String, String> linkedMemoryPreview){
        this.id = id;
        this.x = x;
        this.y = y;
        this.block = block;
        this.privileged = privileged;
        this.code = code;
        this.codeHash = codeHash;
        this.links = Collections.unmodifiableList(links);
        this.linkValue = linkValue;
        this.instructionCount = instructionCount;
        this.running = running;
        this.runtimeCounter = runtimeCounter;
        this.runtimePrintBuffer = runtimePrintBuffer == null ? "" : runtimePrintBuffer;
        this.runtimeVars = Collections.unmodifiableMap(runtimeVars);
        this.linkedMemoryPreview = Collections.unmodifiableMap(linkedMemoryPreview);
    }

    public static ProcessorSnapshot from(LogicBlock.LogicBuild build){
        List<LogicLinkSnapshot> links = new ArrayList<LogicLinkSnapshot>();
        Map<String, String> memoryPreview = new LinkedHashMap<String, String>();
        int validCount = 0;
        for(int i = 0; i < build.links.size; i++){
            LogicLink link = build.links.get(i);
            String targetBlock = "";
            String targetTeam = "";
            mindustry.gen.Building target = link.lastBuild;
            if(target == null && mindustry.Vars.world != null){
                target = mindustry.Vars.world.build(link.x, link.y);
            }
            if(target != null){
                targetBlock = target.block == null ? "" : target.block.name;
                targetTeam = target.team == null ? "" : target.team.name;
                if(link.valid && target instanceof MemoryBlock.MemoryBuild && memoryPreview.size() < 4){
                    memoryPreview.put(link.name, summarizeMemoryBuild((MemoryBlock.MemoryBuild)target));
                }
            }
            links.add(new LogicLinkSnapshot(link.valid ? validCount++ : -1, link.x, link.y, link.name, targetBlock, targetTeam, link.valid));
        }
        int instructions = 0;
        int counter = 0;
        String printBuf = "";
        Map<String, String> vars = new LinkedHashMap<String, String>();
        try{
            if(build.executor != null){
                instructions = build.executor.instructions == null ? 0 : build.executor.instructions.length;
                if(build.executor.counter != null) counter = (int)build.executor.counter.numval;
                if(build.executor.textBuffer != null) printBuf = TextUtil.limit(build.executor.textBuffer.toString(), 400);
                if(build.executor.vars != null){
                    for(LVar v : build.executor.vars){
                        if(v == null || v.name == null || v.constant || v.name.startsWith("___")) continue;
                        if(vars.size() >= 24) break;
                        String val = v.isobj
                            ? (v.objval == null ? "null" : TextUtil.limit(String.valueOf(v.objval), 48))
                            : formatNum(v.numval);
                        vars.put(v.name, val);
                    }
                }
            }
        }catch(Throwable ignored){
        }
        boolean running = build.enabled && instructions > 0 && (Vars.state == null || !Vars.state.isPaused());
        String code = build.code == null ? "" : build.code;
        return new ProcessorSnapshot(build.id, build.tileX(), build.tileY(),
            build.block == null ? "" : build.block.name,
            build.block instanceof LogicBlock && ((LogicBlock)build.block).privileged,
            code, mlogcopilot.util.Hashing.sha256(code), links, validCount, instructions, running,
            counter, printBuf, vars, memoryPreview);
    }

    private static String formatNum(double num){
        if(Double.isNaN(num) || Double.isInfinite(num)) return String.valueOf(num);
        if(num == Math.rint(num) && Math.abs(num) < 1e15) return String.valueOf((long)num);
        return String.valueOf(num);
    }

    private static String summarizeMemoryBuild(MemoryBlock.MemoryBuild build){
        if(build == null) return "len=0";
        try{
            // Mindustry v160.1+ split memory into private numberMemory + objectMemory
            double[] nums = readDoubleArrayField(build, "numberMemory");
            Object[] objs = readObjectArrayField(build, "objectMemory");
            if(nums != null || objs != null){
                return summarizeMemory(nums, objs);
            }
            // Mindustry v159.x exposed public double[] memory
            double[] legacy = readDoubleArrayField(build, "memory");
            if(legacy != null){
                return summarizeMemory(legacy, null);
            }
        }catch(Throwable ignored){
        }
        return "len=0";
    }

    private static double[] readDoubleArrayField(Object target, String name){
        try{
            java.lang.reflect.Field f = target.getClass().getDeclaredField(name);
            f.setAccessible(true);
            Object val = f.get(target);
            return val instanceof double[] ? (double[])val : null;
        }catch(Throwable ignored){
            return null;
        }
    }

    private static Object[] readObjectArrayField(Object target, String name){
        try{
            java.lang.reflect.Field f = target.getClass().getDeclaredField(name);
            f.setAccessible(true);
            Object val = f.get(target);
            return val instanceof Object[] ? (Object[])val : null;
        }catch(Throwable ignored){
            return null;
        }
    }

    private static String summarizeMemory(double[] memory, Object[] objects){
        int len = Math.max(memory == null ? 0 : memory.length, objects == null ? 0 : objects.length);
        if(len == 0) return "len=0";
        StringBuilder sb = new StringBuilder("len=").append(len);
        int shown = 0;
        for(int i = 0; i < len && shown < 24; i++){
            Object obj = (objects != null && i < objects.length) ? objects[i] : null;
            if(obj != null && !"java.lang.Object".equals(obj.getClass().getName())){
                sb.append(shown == 0 ? " [" : ", ").append(i).append('=').append(TextUtil.limit(String.valueOf(obj), 32));
                shown++;
            }else if(memory != null && i < memory.length && memory[i] != 0.0){
                sb.append(shown == 0 ? " [" : ", ").append(i).append('=').append(formatNum(memory[i]));
                shown++;
            }
        }
        if(shown > 0) sb.append(']');
        else sb.append(" (all zero)");
        return sb.toString();
    }

    public List<String> linkNames(){
        List<String> result = new ArrayList<String>();
        for(LogicLinkSnapshot link : links) if(link.valid) result.add(link.name);
        return result;
    }
}
