package mlogcopilot.game;

import mindustry.Vars;
import mindustry.world.blocks.logic.LogicBlock;
import mindustry.world.blocks.logic.LogicBlock.LogicLink;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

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

    private ProcessorSnapshot(int id, int x, int y, String block, boolean privileged, String code, String codeHash, List<LogicLinkSnapshot> links, int linkValue, int instructionCount, boolean running){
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
    }

    public static ProcessorSnapshot from(LogicBlock.LogicBuild build){
        List<LogicLinkSnapshot> links = new ArrayList<LogicLinkSnapshot>();
        int validCount = 0;
        for(int i = 0; i < build.links.size; i++){
            LogicLink link = build.links.get(i);
            String targetBlock = "";
            String targetTeam = "";
            if(link.lastBuild != null){
                targetBlock = link.lastBuild.block == null ? "" : link.lastBuild.block.name;
                targetTeam = link.lastBuild.team == null ? "" : link.lastBuild.team.name;
            }else if(mindustry.Vars.world != null){
                mindustry.gen.Building target = mindustry.Vars.world.build(link.x, link.y);
                if(target != null){
                    targetBlock = target.block == null ? "" : target.block.name;
                    targetTeam = target.team == null ? "" : target.team.name;
                }
            }
            links.add(new LogicLinkSnapshot(link.valid ? validCount++ : -1, link.x, link.y, link.name, targetBlock, targetTeam, link.valid));
        }
        int instructions = 0;
        try{
            instructions = build.executor == null || build.executor.instructions == null ? 0 : build.executor.instructions.length;
        }catch(Throwable ignored){
        }
        boolean running = build.enabled && instructions > 0 && (Vars.state == null || !Vars.state.isPaused());
        String code = build.code == null ? "" : build.code;
        return new ProcessorSnapshot(build.id, build.tileX(), build.tileY(), build.block == null ? "" : build.block.name, build.block instanceof LogicBlock && ((LogicBlock)build.block).privileged, code, mlogcopilot.util.Hashing.sha256(code), links, validCount, instructions, running);
    }

    public List<String> linkNames(){
        List<String> result = new ArrayList<String>();
        for(LogicLinkSnapshot link : links) if(link.valid) result.add(link.name);
        return result;
    }
}
