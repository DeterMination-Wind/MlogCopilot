package mlogcopilot.game;

import arc.struct.Seq;
import arc.util.serialization.JsonValue;
import mindustry.Vars;
import mindustry.world.blocks.logic.LogicBlock;
import mindustry.world.blocks.logic.LogicBlock.LogicLink;
import mlogcopilot.mlog.LinkReport;
import mlogcopilot.mlog.MlogDiagnostic;
import mlogcopilot.mlog.MlogLexer;
import mlogcopilot.mlog.MlogPatch;
import mlogcopilot.mlog.MlogValidationResult;
import mlogcopilot.mlog.MlogValidator;
import mlogcopilot.mlog.SugarBridge;
import mlogcopilot.util.Hashing;
import mlogcopilot.util.TextUtil;

import java.nio.charset.Charset;
import mlogcopilot.mlog.MlogSimulator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;

import static mlogcopilot.llm.JsonSupport.*;

/** Read-only tools for the worker thread. Only the validator enters the game thread. */
final class MlogTools{
    private MlogTools(){
    }

    private static String code(GameSnapshot snapshot, JsonValue args){
        ProcessorSnapshot target = snapshot.focusedProcessor;
        if(!args.has("code") && target == null) throw new IllegalArgumentException("No focused processor. Pass code explicitly.");
        String code = args.getString("code", target == null ? "" : target.code);
        if(code.length() > MlogValidator.MAX_SOURCE_BYTES || code.getBytes(Charset.forName("UTF-8")).length > MlogValidator.MAX_SOURCE_BYTES){
            throw new IllegalArgumentException("Source exceeds " + MlogValidator.MAX_SOURCE_BYTES + " UTF-8 bytes");
        }
        return code;
    }

    static JsonValue validate(GameSnapshot snapshot, JsonValue args){
        ProcessorSnapshot target = snapshot.focusedProcessor;
        String code = code(snapshot, args);
        boolean requestedWorld = args.has("world") && args.getBoolean("world", false);
        boolean world = target != null ? target.privileged : requestedWorld;
        MlogValidationResult validation = new MlogValidator().validateInGame(code, world,
            target == null ? null : new HashSet<>(target.linkNames()));
        JsonValue result = object(), problems = array();
        put(result, "world", world);
        put(result, "instructions", validation.instructionCount);
        put(result, "parsedOnly", Vars.logicVars == null);
        put(result, "errors", validation.errorCount());
        put(result, "warnings", validation.warningCount());
        for(MlogDiagnostic problem : validation.diagnostics){
            if(problems.size >= 20) break;
            JsonValue item = object();
            put(item, "line", problem.line);
            put(item, "column", problem.column);
            put(item, "severity", problem.severity.name());
            put(item, "message", TextUtil.limit(problem.message, 250));
            BuiltinGameTools.append(problems, item);
        }
        put(result, "diagnostics", problems);
        put(result, "moreDiagnostics", validation.diagnostics.size() > problems.size);

        // Same wire format and relative coordinates as LogicBuild.config().
        Seq<LogicLink> relative = new Seq<>();
        if(target != null){
            for(LogicLinkSnapshot link : target.links){
                relative.add(new LogicLink(link.x - target.x, link.y - target.y, link.name, true));
            }
        }
        String payload = validation.compiledCode != null && !validation.compiledCode.isEmpty() ? validation.compiledCode : code;
        int bytes = LogicBlock.compress(payload, relative).length;
        put(result, "compressedBytes", bytes);
        put(result, "compressedLimit", 16000);
        put(result, "storage", target == null ? "estimate-without-links" : bytes > 16000 ? "exceeded" : "fits");
        if(target != null && args.has("world") && requestedWorld != target.privileged){
            put(result, "worldOverrideWarning", "Ignored world=" + requestedWorld + " because focused processor privileged=" + target.privileged);
        }
        put(result, "ok", !validation.hasErrors() && bytes <= 16000);
        return result;
    }

    static JsonValue analyze(GameSnapshot snapshot, JsonValue args){
        String source = code(snapshot, args);
        if(SugarBridge.looksLikeCodeView(source)){
            throw new IllegalArgumentException("Source looks like LogicSugar code-view syntax (Python/TS/C++), not block-sugar or vanilla Mlog");
        }
        String analysisCode = source;
        boolean compiledFromSugar = false;
        if(SugarBridge.containsSugar(source)){
            if(!SugarBridge.isAvailable()){
                throw new IllegalArgumentException("Program uses LogicSugar statements, but LogicSugar mod is not installed.");
            }
            SugarBridge.CompileResult compiled = SugarBridge.compile(source);
            if(!compiled.ok) throw new IllegalArgumentException(compiled.error);
            analysisCode = compiled.compiled;
            compiledFromSugar = true;
        }
        MlogLexer.Source sourceInfo = MlogLexer.scan(analysisCode);
        JsonValue result = object(), counts = object(), jumps = array();
        int budget = Math.min(1000, mindustry.logic.LExecutor.maxInstructions);
        put(result, "compiledFromSugar", compiledFromSugar);
        put(result, "instructions", sourceInfo.instructionCount);
        put(result, "instructionLimit", budget);
        put(result, "remaining", budget - sourceInfo.instructionCount);
        put(result, "labels", sourceInfo.labelCount);
        put(result, "labelLimit", MlogValidator.MAX_LABELS);
        Map<String,Integer> ops = new LinkedHashMap<>();
        int jumpCount = 0;
        for(MlogLexer.Line line : sourceInfo.lines){
            if(!line.isInstruction()) continue;
            String op = line.tokens.get(0);
            ops.put(op, ops.containsKey(op) ? ops.get(op) + 1 : 1);
            if(!op.equals("jump") || line.tokens.size() < 2) continue;
            jumpCount++;
            if(jumps.size >= 32) continue;
            JsonValue jump = object();
            put(jump, "line", line.line);
            put(jump, "from", line.instructionIndex);
            String name = line.tokens.get(1);
            Integer target;
            try{ target = Integer.parseInt(name); }
            catch(NumberFormatException notNumeric){ target = sourceInfo.labels.get(name); }
            if(target == null){
                put(jump, "unresolved", TextUtil.limit(name, 48));
            }else{
                put(jump, "to", target);
                put(jump, "backward", target <= line.instructionIndex);
            }
            BuiltinGameTools.append(jumps, jump);
        }
        for(Map.Entry<String,Integer> entry : ops.entrySet()){
            if(counts.size >= 64) break;
            if(entry.getKey().length() <= 48){
                JsonValue count = new JsonValue(entry.getValue().longValue());
                count.name = entry.getKey();
                BuiltinGameTools.append(counts, count);
            }
        }
        put(result, "operations", counts);
        put(result, "jumps", jumps);
        put(result, "truncated", counts.size < ops.size() || jumps.size < jumpCount);
        return result;
    }

    static JsonValue links(GameSnapshot snapshot, JsonValue args){
        Map<String,String> types = new LinkedHashMap<>();
        ProcessorSnapshot processor = snapshot.focusedProcessor;
        if(processor != null){
            for(LogicLinkSnapshot link : processor.links){
                if(link.valid) types.put(link.name, link.targetBlock);
            }
        }
        JsonValue result = object(), uses = array();
        var report = LinkReport.inspect(MlogLexer.scan(code(snapshot, args)), types);
        for(LinkReport.Use use : report){
            if(uses.size >= 32) break;
            JsonValue entry = object();
            put(entry, "line", use.line.line);
            put(entry, "name", TextUtil.limit(use.name, 64));
            put(entry, "requires", use.kind);
            put(entry, "status", use.status);
            put(entry, "actual", use.actual);
            BuiltinGameTools.append(uses, entry);
        }
        put(result, "focused", processor != null);
        put(result, "validLinks", types.size());
        put(result, "uses", uses);
        put(result, "truncated", uses.size < report.size());
        return result;
    }

    static JsonValue patch(GameSnapshot snapshot, JsonValue args){
        String source = code(snapshot, args);
        int start = args.getInt("start"), end = args.getInt("end");
        if(start < 0 || end < start) throw new IllegalArgumentException("Expected 0 <= start <= end");
        String baseHash = args.getString("baseHash", Hashing.sha256(source));
        MlogPatch patch = new MlogPatch("", baseHash, start, end, args.getString("replacement"));
        String proposed = patch.apply(source);
        JsonValue result = object();
        put(result, "baseHash", baseHash);
        put(result, "newHash", Hashing.sha256(proposed));
        put(result, "instructions", MlogLexer.scan(proposed).instructionCount);
        put(result, "truncated", proposed.length() > 5000);
        put(result, "preview", TextUtil.limit(proposed, 5000));
        return result;
    }

    static JsonValue simulate(GameSnapshot snapshot, JsonValue args){
        ProcessorSnapshot target = snapshot.focusedProcessor;
        String src = code(snapshot, args);
        boolean world = target != null && target.privileged;
        int maxSteps = args.getInt("maxSteps", MlogSimulator.DEFAULT_MAX_STEPS);
        Map<String, Object> mockVars = new LinkedHashMap<>();
        String rawVars = args.getString("mockVars", "").trim();
        if(!rawVars.isEmpty()){
            try{
                JsonValue parsed = parse(rawVars);
                if(parsed != null && parsed.isObject()){
                    for(JsonValue child = parsed.child; child != null; child = child.next){
                        if(child.name == null) continue;
                        if(child.isNumber()) mockVars.put(child.name, Double.valueOf(child.asDouble()));
                        else if(child.isBoolean()) mockVars.put(child.name, Boolean.valueOf(child.asBoolean()));
                        else if(child.isString()) mockVars.put(child.name, child.asString());
                    }
                }
            }catch(RuntimeException ignored){
            }
        }
        return MlogSimulator.simulate(src, world, maxSteps, mockVars);
    }
}
