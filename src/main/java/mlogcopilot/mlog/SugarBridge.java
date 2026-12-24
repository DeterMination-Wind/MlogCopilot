package mlogcopilot.mlog;

import mindustry.Vars;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Optional runtime bridge to the LogicSugar mod ({@code mindustry.logic.SugarCompiler}).
 * Uses reflection only so MlogCopilot runs cleanly with or without LogicSugar installed
 * and stays compatible with Android D8 {@code --min-api 14}.
 */
public final class SugarBridge{
    private static final String COMPILER_CLASS = "mindustry.logic.SugarCompiler";
    private static final String STATEMENTS_CLASS = "mindustry.logic.SugarStatements";
    private static final Pattern CODE_VIEW_PY_DEF = Pattern.compile("^\\s*(def|class)\\s+[^#]+:\\s*$");
    private static final Pattern CODE_VIEW_PY_FOR = Pattern.compile("^\\s*for\\s+[^#]+\\s+in\\s+[^:]+:\\s*$");
    private static final Pattern CODE_VIEW_PY_BLOCK = Pattern.compile("^\\s*(if|elif|else|while)\\b.*:\\s*$");
    private static final Pattern CODE_VIEW_METHOD = Pattern.compile("^\\s*[A-Za-z_][\\w-]*\\s*=\\s*(Math\\.(floor|emod|idiv|logn)\\(|unitpool\\(|ulocate\\.[a-zA-Z]+\\(|ucontrol\\.[a-zA-Z]+\\(|draw\\.[a-zA-Z]+\\(|control\\.[a-zA-Z]+\\()");
    private static final Pattern CODE_VIEW_DOTTED = Pattern.compile("\\bMath\\.(floor|emod|idiv|logn)\\s*\\(|\\b(ulocate|ucontrol|draw|control)\\.[A-Za-z]+\\s*\\(|\\bunitpool\\s*\\(");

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

    /** Result of converting LogicSugar's Python/TS/C++ code-view source into block-sugar source. */
    public static final class CodeViewResult{
        public final boolean ok;
        public final String sugar;
        public final String error;

        public CodeViewResult(boolean ok, String sugar, String error){
            this.ok = ok;
            this.sugar = sugar == null ? "" : sugar;
            this.error = error == null ? "" : error;
        }

        public static CodeViewResult success(String sugar){
            return new CodeViewResult(true, sugar, "");
        }

        public static CodeViewResult failure(String error){
            return new CodeViewResult(false, "", error == null || error.trim().isEmpty() ? "LogicSugar code-view conversion failed" : error);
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
     * Heuristic check for whether {@code source} uses LogicSugar block statements. Vanilla Mlog
     * instructions never start with a LogicSugar opcode. Python/TS/C++ code-view source must be
     * converted through {@link #codeViewToSugar} instead; see {@link #looksLikeCodeView}.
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

    /** Detects LogicSugar Python/TS/C++ code-view source that is not valid block-sugar or vanilla Mlog. */
    public static boolean looksLikeCodeView(String source){
        if(source == null || source.isEmpty()) return false;
        for(String raw : source.split("\n", -1)){
            // Strip comments and string literals first so `else:` labels, inline `# ...:` comments,
            // and printed strings containing "if"/"ulocate(" never trigger a false positive.
            String cleaned = stripCommentsAndStrings(raw.replace("\r", ""));
            String trimmed = cleaned.trim();
            if(trimmed.isEmpty()) continue;
            // `if:`, `elif:`, `else:`, `while:` are legal Mlog jump labels. Only treat them as
            // Python when another code-view feature is present elsewhere in the source.
            if(trimmed.matches("(if|elif|else|while)\\s*:")) continue;
            if(CODE_VIEW_PY_DEF.matcher(cleaned).matches()
                || CODE_VIEW_PY_FOR.matcher(cleaned).matches()
                || CODE_VIEW_PY_BLOCK.matcher(cleaned).matches()
                || CODE_VIEW_METHOD.matcher(cleaned).find()
                || CODE_VIEW_DOTTED.matcher(cleaned).find()){
                return true;
            }
            if((trimmed.startsWith("let ") || trimmed.startsWith("auto ") || (trimmed.startsWith("const ") && trimmed.contains("=")))
                && trimmed.contains(";")){
                return true;
            }
        }
        return false;
    }

    /** Removes inline # comments and quoted string contents while keeping line structure. */
    private static String stripCommentsAndStrings(String line){
        if(line == null || line.isEmpty()) return "";
        StringBuilder out = new StringBuilder(line.length());
        char quote = 0;
        boolean escaped = false;
        for(int i = 0; i < line.length(); i++){
            char c = line.charAt(i);
            if(quote != 0){
                if(escaped){
                    escaped = false;
                }else if(c == '\\'){
                    escaped = true;
                }else if(c == quote){
                    quote = 0;
                    out.append(' ');
                }
                continue;
            }
            if(c == '\'' || c == '"'){
                quote = c;
                out.append(' ');
                continue;
            }
            if(c == '#') break;
            out.append(c);
        }
        return out.toString();
    }

    /** Current LogicSugar code-view language id ("ts", "cpp", or "python"), defaulting to "ts". */
    public static String codeStyleId(){
        try{
            Class<?> settings = loadSugarClass("logicsugar.LogicSugarSettings", true);
            Object language = settings.getMethod("codeStyle").invoke(null);
            if(language != null){
                Field id = language.getClass().getField("id");
                Object value = id.get(language);
                if(value instanceof String s && !s.isEmpty()) return s;
            }
        }catch(Throwable ignored){
        }
        return "ts";
    }

    /**
     * Converts LogicSugar code-view source (Python/TS/C++) into block-sugar source using the
     * installed LogicSugar mod's TypeScript bridge. Returns a structured failure when LogicSugar
     * is unavailable, the source has errors, or conversion fails.
     */
    public static CodeViewResult codeViewToSugar(String source, String languageId, boolean privileged, Set<String> links){
        return codeViewToSugar(source, languageId, privileged, links, null);
    }

    /**
     * Same as {@link #codeViewToSugar(String, String, boolean, Set)} but can read the editor's
     * effective LogicSugar library index when {@code editor} is provided.
     */
    public static CodeViewResult codeViewToSugar(String source, String languageId, boolean privileged,
                                                 Set<String> links, Object editor){
        if(source == null || source.trim().isEmpty()) return CodeViewResult.failure("Empty LogicSugar code-view source");
        try{
            Class<?> languageClass = loadSugarClass("logicsugar.assist.ts.CodeLanguage", true);
            Class<?> contextClass = loadSugarClass("logicsugar.assist.ts.TsDiagnosticsEngine$AnalysisContext", true);
            Class<?> bridgeClass = loadSugarClass("logicsugar.assist.ts.TsBridge", true);
            Object language = languageClass.getMethod("fromId", String.class).invoke(null, languageId == null ? "ts" : languageId);
            Set<String> linked = links == null ? Collections.<String>emptySet() : new LinkedHashSet<>(links);
            Set<String> libraryFunctions = new LinkedHashSet<>();
            Map<String, Integer> libraryArity = new LinkedHashMap<>();
            collectLibraryContext(editor, libraryFunctions, libraryArity);
            Object context = contextClass
                .getConstructor(boolean.class, boolean.class, Set.class, Set.class, Map.class, languageClass)
                .newInstance(privileged, false, linked, libraryFunctions, libraryArity, language);
            Object result = bridgeClass.getMethod("tsToSugar", String.class, contextClass).invoke(null, source, context);
            if(result == null) return CodeViewResult.failure("LogicSugar code-view bridge returned no result");
            String firstError = firstDiagnosticError(result);
            if(firstError != null && !firstError.isEmpty()) return CodeViewResult.failure(firstError);
            Object sugar = result.getClass().getField("sugarCode").get(result);
            if(sugar instanceof String s && !s.trim().isEmpty()) return CodeViewResult.success(s);
            return CodeViewResult.failure("LogicSugar code-view conversion produced no block-sugar source");
        }catch(InvocationTargetException wrapped){
            Throwable cause = wrapped.getCause();
            String msg = cause == null ? wrapped.getMessage() : cause.getMessage();
            return CodeViewResult.failure(msg == null || msg.trim().isEmpty() ? "LogicSugar code-view conversion failed" : msg);
        }catch(Throwable error){
            String msg = error.getMessage();
            return CodeViewResult.failure(msg == null || msg.trim().isEmpty()
                ? "LogicSugar code-view conversion unavailable: " + error.getClass().getSimpleName() : msg);
        }
    }

    private static String firstDiagnosticError(Object result){
        try{
            Object diagnostics = result.getClass().getField("diagnostics").get(result);
            if(!(diagnostics instanceof Iterable<?> values)) return null;
            for(Object diagnostic : values){
                if(diagnostic == null) continue;
                Object severity = diagnostic.getClass().getField("severity").get(diagnostic);
                if(severity != null && "ERROR".equals(String.valueOf(severity))){
                    Object message = diagnostic.getClass().getField("message").get(diagnostic);
                    if(message != null && !String.valueOf(message).trim().isEmpty()) return String.valueOf(message);
                }
            }
        }catch(Throwable ignored){
        }
        return null;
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

    private static void collectLibraryContext(Object editor, Set<String> names, Map<String, Integer> arity){
        boolean found = false;
        try{
            if(editor != null){
                Object effective = fieldValue(editor, "effectiveLibrary");
                Object index = effective == null ? null : fieldValue(effective, "index");
                found = addLibraryFunctions(index, names, arity);
            }
            if(!found){
                Class<?> functionsClass = loadSugarClass("mindustry.logic.SugarFunctions", true);
                Object local = functionsClass.getMethod("library").invoke(null);
                addLibraryFunctions(local, names, arity);
            }
        }catch(Throwable ignored){
        }
    }

    private static boolean addLibraryFunctions(Object libraryIndex, Set<String> names, Map<String, Integer> arity){
        if(libraryIndex == null) return false;
        Object functions = fieldValue(libraryIndex, "functions");
        if(!(functions instanceof Map<?, ?> map) || map.isEmpty()) return false;
        for(Map.Entry<?, ?> entry : map.entrySet()){
            if(!(entry.getKey() instanceof String name) || entry.getValue() == null) continue;
            Object params = fieldValue(entry.getValue(), "params");
            int count = params instanceof java.util.Collection<?> values ? values.size() : 0;
            names.add(name);
            arity.put(name, count);
        }
        return !names.isEmpty();
    }

    private static Object fieldValue(Object target, String name){
        if(target == null) return null;
        for(Class<?> type = target.getClass(); type != null; type = type.getSuperclass()){
            try{
                Field field = type.getDeclaredField(name);
                field.setAccessible(true);
                return field.get(target);
            }catch(NoSuchFieldException ignored){
            }catch(Throwable ignored){
                return null;
            }
        }
        return null;
    }
}
