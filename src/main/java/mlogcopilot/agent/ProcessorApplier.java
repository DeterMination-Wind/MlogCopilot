package mlogcopilot.agent;

import arc.struct.Seq;
import mindustry.Vars;
import mindustry.gen.Call;
import mindustry.world.blocks.logic.LogicBlock;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mindustry.world.blocks.logic.LogicBlock.LogicLink;
import mlogcopilot.util.Hashing;

public final class ProcessorApplier{
    private static final int MAX_COMPRESSED_BYTES = 16000;

    private ProcessorApplier(){
    }

    public static ApplyResult apply(LogicBuild build, String expectedHash, String code){
        return apply(build, expectedHash, code, null);
    }

    public static ApplyResult apply(LogicBuild build, String expectedHash, String code, Seq<LogicLink> requestedLinks){
        if(build == null) return new ApplyResult(ApplyStatus.FAILED, "No processor is selected", null);
        if(!build.isValid()) return new ApplyResult(ApplyStatus.FAILED, "Selected processor is no longer valid", null);
        String current = build.code == null ? "" : build.code;
        if(expectedHash != null && expectedHash.length() > 0 && !expectedHash.equals(Hashing.sha256(current))){
            return new ApplyResult(ApplyStatus.STALE, "Processor code changed while the request was running", null);
        }
        LogicBlock block = build.block instanceof LogicBlock ? (LogicBlock)build.block : null;
        if(block == null) return new ApplyResult(ApplyStatus.FAILED, "Selected building is not a logic processor", null);
        try{
            if(!block.accessible()) return new ApplyResult(ApplyStatus.PERMISSION_DENIED, "Current rules do not allow configuring this processor", null);
        }catch(Throwable error){
            return new ApplyResult(ApplyStatus.PERMISSION_DENIED, "Processor accessibility could not be verified", null);
        }

        final boolean editor = Vars.state != null && Vars.state.rules != null && Vars.state.rules.editor;
        final boolean multiplayer = Vars.net != null && Vars.net.active();
        if(Vars.player != null && !editor && Vars.state != null && Vars.state.teams != null){
            try{
                if(!build.interactable(Vars.player.team())){
                    return new ApplyResult(ApplyStatus.PERMISSION_DENIED, "Cannot configure a processor belonging to another team", null);
                }
            }catch(Throwable error){
                return new ApplyResult(ApplyStatus.PERMISSION_DENIED, "Processor team permission could not be verified", null);
            }
        }
        if(multiplayer && Vars.player == null){
            return new ApplyResult(ApplyStatus.FAILED, "No active player for multiplayer processor apply", null);
        }

        Seq<LogicLink> links = requestedLinks == null ? build.relativeConnections() : relativeLinks(build, requestedLinks);
        byte[] configuration;
        try{
            configuration = LogicBlock.compress(code == null ? "" : code, links);
        }catch(Throwable error){
            return new ApplyResult(ApplyStatus.FAILED, "Could not encode processor configuration: " + error.getMessage(), null);
        }
        if(configuration.length > MAX_COMPRESSED_BYTES){
            return new ApplyResult(ApplyStatus.TOO_LARGE, "Compressed processor configuration exceeds " + MAX_COMPRESSED_BYTES + " bytes", null);
        }

        final byte[] oldConfiguration = build.config();
        try{
            if(multiplayer){
                Call.tileConfig(Vars.player, build, configuration);
                return new ApplyResult(ApplyStatus.UNKNOWN, "Configuration request sent; the server has final authority", null);
            }
            build.configure(configuration);
            final LogicBuild target = build;
            return new ApplyResult(ApplyStatus.SUCCESS, "Processor configuration applied", () -> target.configure(oldConfiguration));
        }catch(Throwable error){
            if(!multiplayer){
                try{ build.configure(oldConfiguration); }catch(Throwable ignored){ }
            }
            return new ApplyResult(ApplyStatus.FAILED, "Configuration failed: " + error.getMessage(), null);
        }
    }

    private static Seq<LogicLink> relativeLinks(LogicBuild build, Seq<LogicLink> links){
        Seq<LogicLink> result = new Seq<LogicLink>(links == null ? 0 : links.size);
        if(links != null){
            for(LogicLink link : links){
                if(link == null) continue;
                LogicLink copy = link.copy();
                copy.x -= build.tileX();
                copy.y -= build.tileY();
                result.add(copy);
            }
        }
        return result;
    }
}
