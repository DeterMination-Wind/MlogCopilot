package mlogcopilot.mlog;

import arc.util.serialization.JsonValue;
import mindustry.logic.LAssembler;
import mindustry.logic.LExecutor;
import mindustry.logic.LVar;
import mlogcopilot.llm.JsonSupport;
import mlogcopilot.util.TextUtil;

import java.util.Map;

/**
 * Isolated offline Mlog dry-run sandbox powered by Mindustry's own {@link LExecutor}.
 * Runs in a fresh executor instance with strict step and wall-clock limits and zero world side effects.
 * Android API 14 compatible.
 */
public final class MlogSimulator{
    public static final int DEFAULT_MAX_STEPS = 120;
    public static final int HARD_MAX_STEPS = 500;
    private static final long MAX_WALL_NANOS = 80_000_000L; // 80ms hard wall-clock budget
    private static final int MAX_VARS_REPORTED = 40;

    private MlogSimulator(){
    }

    public static JsonValue simulate(String rawCode, boolean privileged, int requestedSteps, Map<String, Object> mockVars){
        JsonValue out = JsonSupport.object();
        String code = rawCode == null ? "" : rawCode;
        if(SugarBridge.containsSugar(code)){
            if(!SugarBridge.isAvailable()){
                JsonSupport.put(out, "ok", false);
                JsonSupport.put(out, "error", "Program uses LogicSugar statements, but LogicSugar mod is not installed.");
                return out;
            }
            SugarBridge.CompileResult compiled = SugarBridge.compile(code);
            if(!compiled.ok){
                JsonSupport.put(out, "ok", false);
                JsonSupport.put(out, "error", compiled.error);
                return out;
            }
            code = compiled.compiled;
            JsonSupport.put(out, "compiledFromSugar", true);
        }

        int maxSteps = Math.max(1, Math.min(requestedSteps <= 0 ? DEFAULT_MAX_STEPS : requestedSteps, HARD_MAX_STEPS));
        if(mindustry.Vars.logicVars == null){
            mindustry.Vars.logicVars = new mindustry.logic.GlobalVars();
        }
        LAssembler asm;
        try{
            asm = LAssembler.assemble(code, privileged);
        }catch(Throwable error){
            JsonSupport.put(out, "ok", false);
            JsonSupport.put(out, "error", "Assembly failed: " + TextUtil.limit(error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage(), 300));
            return out;
        }
        if(asm == null || asm.instructions == null || asm.instructions.length == 0){
            JsonSupport.put(out, "ok", false);
            JsonSupport.put(out, "error", "No executable instructions assembled.");
            return out;
        }

        LExecutor exec = new LExecutor();
        exec.load(asm);

        // Apply optional mock scalar/string variables before stepping
        if(mockVars != null && !mockVars.isEmpty()){
            for(Map.Entry<String, Object> entry : mockVars.entrySet()){
                LVar v = exec.optionalVar(entry.getKey());
                if(v == null || v.constant) continue;
                Object val = entry.getValue();
                if(val instanceof Number){
                    v.setnum(((Number)val).doubleValue());
                }else if(val instanceof Boolean){
                    v.setbool(((Boolean)val).booleanValue());
                }else if(val instanceof String){
                    v.setobj(val);
                }
            }
        }

        int stepsRun = 0;
        int wraps = 0;
        int prevCounter = -1;
        boolean timedOut = false;
        String runtimeError = "";
        long deadline = System.nanoTime() + MAX_WALL_NANOS;

        for(int i = 0; i < maxSteps; i++){
            if(System.nanoTime() > deadline){
                timedOut = true;
                break;
            }
            int curCounter = exec.counter == null ? 0 : (int)exec.counter.numval;
            if(curCounter < 0 || curCounter >= exec.instructions.length){
                curCounter = 0;
                if(exec.counter != null) exec.counter.numval = 0;
                wraps++;
            }
            if(prevCounter >= 0 && curCounter <= prevCounter && curCounter == 0){
                wraps++;
            }
            prevCounter = curCounter;
            try{
                exec.runOnce();
                stepsRun++;
            }catch(Throwable err){
                runtimeError = err.getMessage() == null ? err.getClass().getSimpleName() : err.getMessage();
                break;
            }
        }

        JsonSupport.put(out, "ok", runtimeError.isEmpty());
        if(!runtimeError.isEmpty()) JsonSupport.put(out, "error", TextUtil.limit(runtimeError, 300));
        JsonSupport.put(out, "instructions", exec.instructions.length);
        JsonSupport.put(out, "stepsRun", stepsRun);
        JsonSupport.put(out, "maxSteps", maxSteps);
        JsonSupport.put(out, "finalCounter", exec.counter == null ? 0 : (int)exec.counter.numval);
        JsonSupport.put(out, "loopWraps", wraps);
        JsonSupport.put(out, "timedOut", timedOut);
        JsonSupport.put(out, "printBuffer", TextUtil.limit(exec.textBuffer == null ? "" : exec.textBuffer.toString(), 400));

        JsonValue varsObj = JsonSupport.object();
        int shown = 0;
        if(exec.vars != null){
            for(LVar v : exec.vars){
                if(v == null || v.name == null || v.constant) continue;
                if(v.name.startsWith("___")) continue;
                if(shown >= MAX_VARS_REPORTED) break;
                if(v.isobj){
                    String str = v.objval == null ? "null" : TextUtil.limit(String.valueOf(v.objval), 80);
                    JsonSupport.put(varsObj, v.name, str);
                }else{
                    double num = v.numval;
                    if(Double.isNaN(num) || Double.isInfinite(num)){
                        JsonSupport.put(varsObj, v.name, String.valueOf(num));
                    }else if(num == Math.rint(num) && Math.abs(num) < 1e15){
                        JsonSupport.put(varsObj, v.name, (long)num);
                    }else{
                        JsonSupport.put(varsObj, v.name, num);
                    }
                }
                shown++;
            }
        }
        JsonSupport.put(out, "vars", varsObj);
        return out;
    }
}
