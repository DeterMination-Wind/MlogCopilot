package mlogcopilot.mlog;

import arc.Core;
import arc.util.serialization.JsonValue;
import mindustry.Vars;
import mindustry.logic.GlobalVars;
import mindustry.logic.LAssembler;
import mindustry.logic.LExecutor;
import mindustry.logic.LVar;
import mlogcopilot.llm.JsonSupport;
import mlogcopilot.util.TextUtil;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Isolated offline Mlog dry-run sandbox powered by Mindustry's {@link LExecutor}.
 * Assembles on the Arc main thread (protecting static LParser buffers), executes ONLY pure-CPU
 * instructions on the caller thread, and stubs all world/unit/building/privileged ops with zero side effects.
 * Android API 14 compatible.
 */
public final class MlogSimulator{
    public static final int DEFAULT_MAX_STEPS = 1000;
    public static final int HARD_MAX_STEPS = 4000;
    private static final int MAX_SOURCE_CHARS = 128 * 1024;
    private static final long MAX_WALL_NANOS = 80_000_000L; // 80ms hard wall-clock budget
    private static final long MAIN_THREAD_ASSEMBLE_TIMEOUT_MS = 5000L;
    private static final int MAX_VARS_REPORTED = 40;

    private static final Set<String> PURE_CPU_INSTRUCTIONS = Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(
        "SetI", "OpI", "SelectI", "LookupI", "PackColorI", "UnpackColorI",
        "PrintI", "PrintCharI", "FormatI", "JumpI", "EndI", "StopI",
        "WaitI", "NoopI", "DrawI", "ReadI"
    )));

    private MlogSimulator(){
    }

    private static final class AssemblyOutcome{
        final LAssembler assembler;
        final boolean compiledFromSugar;
        final String error;

        AssemblyOutcome(LAssembler assembler, boolean compiledFromSugar, String error){
            this.assembler = assembler;
            this.compiledFromSugar = compiledFromSugar;
            this.error = error;
        }
    }

    public static JsonValue simulate(String rawCode, boolean privileged, int requestedSteps, Map<String, Object> mockVars){
        JsonValue out = JsonSupport.object();
        String code = rawCode == null ? "" : rawCode;
        if(code.length() > MAX_SOURCE_CHARS){
            JsonSupport.put(out, "ok", false);
            JsonSupport.put(out, "error", "Source exceeds simulator limit of " + MAX_SOURCE_CHARS + " chars.");
            return out;
        }

        AssemblyOutcome assembled = assembleSafely(code);
        if(assembled.compiledFromSugar){
            JsonSupport.put(out, "compiledFromSugar", true);
        }
        if(assembled.error != null){
            JsonSupport.put(out, "ok", false);
            JsonSupport.put(out, "error", assembled.error);
            return out;
        }
        LAssembler asm = assembled.assembler;
        if(asm == null || asm.instructions == null || asm.instructions.length == 0){
            JsonSupport.put(out, "ok", false);
            JsonSupport.put(out, "error", "No executable instructions assembled.");
            return out;
        }

        LExecutor exec = new LExecutor();
        exec.load(asm);

        // Enforce strict pure-CPU allowlist: stub any world/unit/building/privileged instruction so
        // exec.runOnce() has 100% zero live-world, unit, or network side effects.
        final Set<String> skippedOps = new LinkedHashSet<String>();
        for(int i = 0; i < exec.instructions.length; i++){
            LExecutor.LInstruction instr = exec.instructions[i];
            if(instr == null) continue;
            String simple = instr.getClass().getSimpleName();
            if(!PURE_CPU_INSTRUCTIONS.contains(simple)){
                final String opName = simple.endsWith("I") ? simple.substring(0, simple.length() - 1) : simple;
                exec.instructions[i] = new LExecutor.LInstruction(){
                    @Override public void run(LExecutor e){
                        skippedOps.add(opName);
                    }
                };
            }
        }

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

        int maxSteps = Math.max(1, Math.min(requestedSteps <= 0 ? DEFAULT_MAX_STEPS : requestedSteps, HARD_MAX_STEPS));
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

        boolean partial = !skippedOps.isEmpty();
        boolean reachedStepCap = runtimeError.isEmpty() && !timedOut && stepsRun >= maxSteps;
        boolean verified = runtimeError.isEmpty() && !partial && !timedOut && !reachedStepCap;
        JsonSupport.put(out, "ok", runtimeError.isEmpty());
        if(!runtimeError.isEmpty()) JsonSupport.put(out, "error", TextUtil.limit(runtimeError, 300));
        JsonSupport.put(out, "sandboxMode", "pure-cpu");
        JsonSupport.put(out, "instructions", exec.instructions.length);
        JsonSupport.put(out, "stepsRun", stepsRun);
        JsonSupport.put(out, "maxSteps", maxSteps);
        JsonSupport.put(out, "finalCounter", exec.counter == null ? 0 : (int)exec.counter.numval);
        JsonSupport.put(out, "loopWraps", wraps);
        JsonSupport.put(out, "timedOut", timedOut);
        JsonSupport.put(out, "partial", partial);
        JsonSupport.put(out, "reachedStepCap", reachedStepCap);
        JsonSupport.put(out, "verified", verified);
        JsonSupport.put(out, "printBuffer", TextUtil.limit(exec.textBuffer == null ? "" : exec.textBuffer.toString(), 400));

        if(partial){
            JsonSupport.put(out, "warning", "World/unit/sensor instructions were stubbed (see skippedOps), so their behavior and control flow were NOT simulated. Do not treat ok=true as verification of unit or world logic.");
        }else if(timedOut){
            JsonSupport.put(out, "warning", "Simulation hit its wall-clock limit before finishing; result is incomplete.");
        }else if(reachedStepCap){
            JsonSupport.put(out, "warning", "Simulation stopped at maxSteps=" + maxSteps + " and may be incomplete; increase maxSteps or reason about the loop bound manually.");
        }

        if(!skippedOps.isEmpty()){
            JsonValue skipped = JsonSupport.array();
            for(String op : skippedOps){
                skipped.addChild(new JsonValue(op));
                skipped.size++;
            }
            JsonSupport.put(out, "skippedOps", skipped);
        }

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

    private static AssemblyOutcome assembleSafely(final String source){
        if(Core.app == null || MlogValidator.isMainThread()){
            return assembleNow(source);
        }
        final AtomicBoolean abandoned = new AtomicBoolean(false);
        FutureTask<AssemblyOutcome> task = new FutureTask<AssemblyOutcome>(new Callable<AssemblyOutcome>(){
            @Override public AssemblyOutcome call(){
                if(abandoned.get()) return new AssemblyOutcome(null, false, "Simulation assembly cancelled.");
                return assembleNow(source);
            }
        });
        Core.app.post(task);
        try{
            return task.get(MAIN_THREAD_ASSEMBLE_TIMEOUT_MS, TimeUnit.MILLISECONDS);
        }catch(InterruptedException interrupted){
            abandoned.set(true);
            task.cancel(false);
            Thread.currentThread().interrupt();
            return new AssemblyOutcome(null, false, "Simulation interrupted.");
        }catch(Exception error){
            abandoned.set(true);
            task.cancel(false);
            return new AssemblyOutcome(null, false, "Assembly timed out or failed: " + TextUtil.limit(
                error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage(), 200));
        }
    }

    private static AssemblyOutcome assembleNow(String rawCode){
        String code = rawCode;
        boolean compiledFromSugar = false;
        if(SugarBridge.looksLikeCodeView(code)){
            return new AssemblyOutcome(null, false,
                "Source looks like LogicSugar code-view syntax (Python/TS/C++), not block-sugar or vanilla Mlog. Translate it first.");
        }
        if(SugarBridge.containsSugar(code)){
            if(!SugarBridge.isAvailable()){
                return new AssemblyOutcome(null, false, "Program uses LogicSugar statements, but LogicSugar mod is not installed.");
            }
            SugarBridge.CompileResult compiled = SugarBridge.compile(code);
            if(!compiled.ok){
                return new AssemblyOutcome(null, false, compiled.error);
            }
            code = compiled.compiled;
            compiledFromSugar = true;
        }
        if(Vars.logicVars == null){
            Vars.logicVars = new GlobalVars();
        }
        try{
            // Always assemble with privileged = false in the sandbox so world instructions are never executable.
            LAssembler asm = LAssembler.assemble(code, false);
            return new AssemblyOutcome(asm, compiledFromSugar, null);
        }catch(Throwable error){
            return new AssemblyOutcome(null, compiledFromSugar, "Assembly failed: " + TextUtil.limit(
                error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage(), 300));
        }
    }
}
