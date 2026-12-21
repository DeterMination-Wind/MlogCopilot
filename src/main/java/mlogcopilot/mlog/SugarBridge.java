package mlogcopilot.mlog;

import mindustry.Vars;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * Optional runtime bridge to the LogicSugar mod ({@code mindustry.logic.SugarCompiler}).
 * Uses reflection only so MlogCopilot runs cleanly with or without LogicSugar installed
 * and stays compatible with Android D8 {@code --min-api 14}.
 */
public final class SugarBridge{
    private static final String COMPILER_CLASS = "mindustry.logic.SugarCompiler";
    private static final String STATEMENTS_CLASS = "mindustry.logic.SugarStatements";

    private static final Set<String> SUGAR_OPCODES = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
        "ifbegin", "ifbeginc", "elif", "else",
        "whilebegin", "whilebeginc",
        "forbegin", "forbeginc",
        "switchbegin", "switchbeginc", "case", "default",
        "break", "continue", "blockend", "forend", "whileend", "switchend",
        "funcdef", "funcdefc", "funccall", "return",
        "unitbind", "unitnext", "unitfree", "unitfor", "unitforc",
        "unitpool", "unitpoolop", "flaglayout",
        "array", "matrix", "arrayinit", "span",
        "const", "comment", "printfmt",
        "datacall", "record", "stack", "queue", "deque", "bitset", "map", "uset", "list", "heap", "chain",
        "workers", "shared", "workerbegin", "workerbeginc", "pforbegin", "pforbeginc",
        "offloaddef", "offloaddefc", "asynccall", "await"
    )));

    private static volatile Boolean testAvailableOverride;
    private static volatile CompilerHook testCompilerOverride;

    public interface CompilerHook{
        CompileResult compile(String sugarCode);
    }

    public static final class CompileResult{
        public final boolean ok;
        public final String compiled;
        public final String error;

        public CompileResult(boolean ok, String compiled, String error){
            this.ok = ok;
            this.compiled = compiled == null ? "" : compiled;
            this.error = error == null ? "" : error;
        }

        public static CompileResult success(String compiled){
            return new CompileResult(true, compiled, "");
        }

        public static CompileResult failure(String error){
            return new CompileResult(false, "", error == null || error.trim().isEmpty() ? "LogicSugar compilation failed" : error);
        }
    }

    private SugarBridge(){
    }

    /** Test-only override; pass nulls to restore normal runtime detection. */
    public static void setTestHooks(Boolean available, CompilerHook compiler){
        testAvailableOverride = available;
        testCompilerOverride = compiler;
    }

    private static Class<?> loadSugarClass(String className, boolean initialize) throws ClassNotFoundException{
        try{
            if(Vars.mods != null && Vars.mods.mainLoader() != null){
                return Class.forName(className, initialize, Vars.mods.mainLoader());
            }
        }catch(Throwable ignored){
        }
        return Class.forName(className, initialize, SugarBridge.class.getClassLoader());
    }

    public static boolean isAvailable(){
        Boolean override = testAvailableOverride;
        if(override != null) return override.booleanValue();
        try{
            loadSugarClass(COMPILER_CLASS, false);
            return true;
        }catch(Throwable ignored){
            return false;
        }
    }

    public static boolean isSugarOpcode(String opcode){
        return opcode != null && SUGAR_OPCODES.contains(opcode);
    }

    /**
     * Heuristic check for whether {@code source} uses LogicSugar statements or inline Expr assignments.
     * Vanilla Mlog instructions never start with a LogicSugar opcode and never use {@code =} as the
     * second token.
     */
    public static boolean containsSugar(String source){
        if(source == null || source.isEmpty()) return false;
        MlogLexer.Source scanned = MlogLexer.scan(source);
        for(MlogLexer.Line line : scanned.lines){
            if(!line.isInstruction() || line.tokens.isEmpty()) continue;
            if(SUGAR_OPCODES.contains(line.tokens.get(0))) return true;
        }
        return false;
    }

    /**
     * Compiles LogicSugar source to vanilla Mlog via {@code SugarCompiler.compile(String)}.
     * Returns a structured failure result if LogicSugar is absent or throws a compile error.
     */
    public static CompileResult compile(String sugarCode){
        CompilerHook hook = testCompilerOverride;
        if(hook != null) return hook.compile(sugarCode == null ? "" : sugarCode);
        if(!isAvailable()){
            return CompileResult.failure("LogicSugar mod is not installed; cannot compile LogicSugar statements");
        }
        try{
            try{
                Class<?> statementsClass = loadSugarClass(STATEMENTS_CLASS, true);
                Method install = statementsClass.getMethod("installParsers");
                install.invoke(null);
            }catch(Throwable ignored){
            }
            Class<?> compilerClass = loadSugarClass(COMPILER_CLASS, true);
            Method compileMethod = compilerClass.getMethod("compile", String.class);
            Object output = compileMethod.invoke(null, sugarCode == null ? "" : sugarCode);
            return CompileResult.success(output == null ? "" : output.toString());
        }catch(InvocationTargetException wrapped){
            Throwable cause = wrapped.getCause();
            String msg = cause == null ? wrapped.getMessage() : cause.getMessage();
            if(msg == null || msg.trim().isEmpty()){
                msg = cause == null ? wrapped.toString() : cause.getClass().getSimpleName();
            }
            return CompileResult.failure("LogicSugar compile error: " + msg);
        }catch(Throwable error){
            String msg = error.getMessage();
            return CompileResult.failure("LogicSugar compile error: " + (msg == null || msg.isEmpty() ? error.getClass().getSimpleName() : msg));
        }
    }
}
