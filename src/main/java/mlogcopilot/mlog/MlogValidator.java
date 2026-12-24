package mlogcopilot.mlog;

import arc.Core;
import mindustry.Vars;
import mindustry.logic.LAssembler;
import mindustry.logic.LExecutor;
import mindustry.logic.LStatement;
import mindustry.logic.LStatements.InvalidStatement;

import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static mlogcopilot.mlog.MlogDiagnostic.Severity.ERROR;
import static mlogcopilot.mlog.MlogDiagnostic.Severity.WARNING;

/** Verification adapted from MlogCli Vanilla (GPLv3) for the current Mindustry runtime. */
public final class MlogValidator{
    public static final int MAX_SOURCE_BYTES = 100 * 1024;
    public static final int MAX_LABELS = 500;
    private static final int PRINT_BUFFER_LIMIT = 400;
    private static final int DRAW_BUFFER_LIMIT = 256;
    private static final Charset UTF_8 = Charset.forName("UTF-8");
    private static volatile Thread mainThread;

    /** Captures the Arc/GL main thread so validateInGame never self-deadlocks if called on it. */
    public static void registerMainThread(){
        mainThread = Thread.currentThread();
    }

    public static boolean isMainThread(){
        Thread main = mainThread;
        return main != null && Thread.currentThread() == main;
    }

    /** Worker thread entry point. Mindustry's LParser uses shared token and jump buffers. */
    public MlogValidationResult validateInGame(String code, boolean privileged, Set<String> linkNames){
        if(Thread.currentThread().isInterrupted()) throw new CancellationException();
        if(Core.app == null || isMainThread()) return validate(code, privileged, null, linkNames);
        FutureTask<MlogValidationResult> task = new FutureTask<>(() -> validate(code, privileged, null, linkNames));
        Core.app.post(task);
        try{
            return task.get(15, TimeUnit.SECONDS);
        }catch(InterruptedException interrupted){
            task.cancel(false);
            Thread.currentThread().interrupt();
            throw new CancellationException();
        }catch(TimeoutException timeout){
            task.cancel(false);
            throw new IllegalStateException("Mindustry timed out while waiting for Mlog validation", timeout);
        }catch(ExecutionException error){
            throw new IllegalStateException("Mindustry validation failed", error.getCause());
        }
    }

    /** Direct calls from the game thread. In headless tests without logicVars only parsing is available. */
    public MlogValidationResult validate(String source, boolean privileged){
        return validate(source, privileged, null, null);
    }

    public MlogValidationResult validate(String source, boolean privileged, MlogKnowledgeBase knowledge, Set<String> linkNames){
        String code = source == null ? "" : source;
        List<MlogDiagnostic> diagnostics = new ArrayList<>();
        if(code.length() > MAX_SOURCE_BYTES || code.getBytes(UTF_8).length > MAX_SOURCE_BYTES){
            diagnostics.add(new MlogDiagnostic(ERROR, 0, 1, "Source exceeds " + MAX_SOURCE_BYTES + " UTF-8 bytes"));
            return new MlogValidationResult(code, 0, diagnostics);
        }
        if(SugarBridge.looksLikeCodeView(code)){
            diagnostics.add(new MlogDiagnostic(ERROR, 0, 1,
                "Source looks like LogicSugar code-view syntax (Python/TS/C++), not block-sugar or vanilla Mlog. "
                    + "Translate it to LogicSugar blocks/vanilla Mlog, or switch LogicSugar to Block Mode and run again."));
            return new MlogValidationResult(code, 0, diagnostics);
        }
        if(SugarBridge.containsSugar(code)){
            return validateSugar(code, privileged, knowledge, linkNames);
        }
        return validateVanilla(code, code, false, privileged, knowledge, linkNames);
    }

    private MlogValidationResult validateSugar(String sugarCode, boolean privileged, MlogKnowledgeBase knowledge, Set<String> linkNames){
        List<MlogDiagnostic> diagnostics = new ArrayList<>();
        if(!SugarBridge.isAvailable()){
            diagnostics.add(new MlogDiagnostic(ERROR, 0, 1,
                "Program contains LogicSugar statements, but LogicSugar mod is not installed. Output vanilla Mlog instead."));
            return new MlogValidationResult(sugarCode, 0, diagnostics);
        }
        SugarBridge.CompileResult compiled = SugarBridge.compile(sugarCode);
        if(!compiled.ok){
            diagnostics.add(new MlogDiagnostic(ERROR, 0, 1, compiled.error));
            return new MlogValidationResult(sugarCode, 0, diagnostics);
        }
        return validateVanilla(sugarCode, compiled.compiled, true, privileged, knowledge, linkNames);
    }

    private MlogValidationResult validateVanilla(String originalCode, String code, boolean compiledFromSugar, boolean privileged, MlogKnowledgeBase knowledge, Set<String> linkNames){
        List<MlogDiagnostic> diagnostics = new ArrayList<>();
        if(code.length() > MAX_SOURCE_BYTES || code.getBytes(UTF_8).length > MAX_SOURCE_BYTES){
            diagnostics.add(new MlogDiagnostic(ERROR, 0, 1, "Compiled source exceeds " + MAX_SOURCE_BYTES + " UTF-8 bytes"));
            return new MlogValidationResult(originalCode, 0, diagnostics);
        }
        MlogLexer.Source scanned = MlogLexer.scan(code);
        int used = scanned.instructionCount;
        int limit = Math.min(1000, knowledge == null ? LExecutor.maxInstructions : knowledge.maxInstructions);
        boolean exceedsBudget = false;
        if(used == 0){
            diagnostics.add(new MlogDiagnostic(ERROR, 0, 1, "No executable instructions"));
            return finishValidation(originalCode, code, used, diagnostics, compiledFromSugar);
        }
        if(used > limit){
            diagnostics.add(new MlogDiagnostic(ERROR, 0, 1, "Instruction count " + used + " exceeds " + limit));
            exceedsBudget = true;
        }
        if(scanned.labelCount > MAX_LABELS){
            diagnostics.add(new MlogDiagnostic(ERROR, 0, 1, "Label count " + scanned.labelCount + " exceeds " + MAX_LABELS));
            exceedsBudget = true;
        }

        // Always run static jump/label/link/buffer checks even when exceeding instruction budget
        // so the agent sees all static errors in one round instead of peeling one error per repair.
        List<MlogLexer.Line> instructions = new ArrayList<>(used);
        Set<String> labels = new HashSet<>();
        for(MlogLexer.Line line : scanned.lines){
            if(line.isInstruction()){
                instructions.add(line);
            }else if(!labels.add(line.label)){
                diagnostics.add(new MlogDiagnostic(ERROR, line.line, line.column, "Duplicate jump label '" + line.label + "'"));
            }
        }
        checkJumpsAndBuffers(scanned, instructions, diagnostics, compiledFromSugar);
        if(linkNames != null){
            for(LinkReport.Use use : LinkReport.inspect(scanned, Collections.<String, String>emptyMap())){
                if(use.status.equals("runtime") || linkNames.contains(use.name) || !use.name.matches("[a-zA-Z_][a-zA-Z0-9_-]*[0-9]")) continue;
                diagnostics.add(new MlogDiagnostic(WARNING, use.line.line, use.line.column, "Unverified " + use.kind + " link '" + use.name + "'"));
            }
        }

        // LParser silently truncates at the instruction limit. Skip LAssembler when over budget.
        if(exceedsBudget){
            return finishValidation(originalCode, code, used, diagnostics, compiledFromSugar);
        }

        try{
            arc.struct.Seq<LStatement> statements = LAssembler.read(code, privileged);
            if(statements.size != used){
                diagnostics.add(new MlogDiagnostic(ERROR, 0, 1, "Parser consumed " + statements.size + " of " + used + " instructions"));
            }
            int invalid = 0;
            for(int i = 0; i < Math.min(used, statements.size) && invalid < 20; i++){
                LStatement statement = statements.get(i);
                MlogLexer.Line line = instructions.get(i);
                String op = line.tokens.get(0);
                if(statement == null || (statement instanceof InvalidStatement && !op.equals("noop")) ||
                    (!privileged && statement.privileged())){
                    diagnostics.add(new MlogDiagnostic(ERROR, line.line, line.column, "Unrecognized, malformed or privileged instruction '" + op + "'"));
                    invalid++;
                }
            }
            if(invalid == 0 && statements.size == used && Vars.logicVars != null){
                int assembled = LAssembler.assemble(code, privileged).instructions.length;
                if(assembled != used){
                    diagnostics.add(new MlogDiagnostic(ERROR, 0, 1, "Assembler emitted " + assembled + " of " + used + " instructions"));
                }
            }
        }catch(RuntimeException error){
            diagnostics.add(new MlogDiagnostic(ERROR, 0, 1, error.getMessage() == null ? "Mindustry could not compile this code" : error.getMessage()));
        }
        return finishValidation(originalCode, code, used, diagnostics, compiledFromSugar);
    }

    private static MlogValidationResult finishValidation(String originalCode, String compiledCode, int used, List<MlogDiagnostic> diagnostics, boolean compiledFromSugar){
        if(compiledFromSugar && !diagnostics.isEmpty()){
            String[] compiledLines = compiledCode.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
            List<MlogDiagnostic> tagged = new ArrayList<>(diagnostics.size());
            for(MlogDiagnostic d : diagnostics){
                String snippet = d.line > 0 ? snippetAround(compiledLines, d.line) : "";
                String msg = d.line > 0
                    ? "[compiled LogicSugar line " + d.line + "] " + d.message + (snippet.isEmpty() ? "" : " | near: " + snippet)
                    : "[compiled LogicSugar] " + d.message;
                tagged.add(new MlogDiagnostic(d.severity, 0, 1, msg));
            }
            return new MlogValidationResult(originalCode, compiledCode, used, tagged);
        }
        return new MlogValidationResult(originalCode, compiledCode, used, diagnostics);
    }

    private static String snippetAround(String[] lines, int oneBasedLine){
        int idx = oneBasedLine - 1;
        if(idx < 0 || idx >= lines.length) return "";
        int from = Math.max(0, idx - 1);
        int to = Math.min(lines.length - 1, idx + 1);
        StringBuilder sb = new StringBuilder();
        for(int i = from; i <= to; i++){
            if(i > from) sb.append(" ; ");
            sb.append(i + 1).append(": ").append(lines[i].trim());
        }
        return sb.toString();
    }

    private void checkJumpsAndBuffers(MlogLexer.Source source, List<MlogLexer.Line> instructions, List<MlogDiagnostic> diagnostics, boolean compiledFromSugar){
        List<Integer> waitIndices = new ArrayList<>();
        int printLiteralChars = 0;
        int drawStreak = 0;
        boolean warnedPrint = false;
        boolean warnedDraw = false;

        for(MlogLexer.Line line : instructions){
            String op = line.tokens.get(0);
            if("wait".equals(op)){
                waitIndices.add(line.instructionIndex);
            }else if("print".equals(op) && line.tokens.size() >= 2){
                String arg = line.tokens.get(1);
                if(arg.length() >= 2 && arg.startsWith("\"") && arg.endsWith("\"")){
                    printLiteralChars += arg.length() - 2;
                    if(!warnedPrint && printLiteralChars > PRINT_BUFFER_LIMIT){
                        diagnostics.add(new MlogDiagnostic(WARNING, line.line, line.column,
                            "Cumulative print literals exceed " + PRINT_BUFFER_LIMIT + " chars without printflush"));
                        warnedPrint = true;
                    }
                }
            }else if("printflush".equals(op)){
                printLiteralChars = 0;
                warnedPrint = false;
            }else if("draw".equals(op)){
                drawStreak++;
                if(!warnedDraw && drawStreak > DRAW_BUFFER_LIMIT){
                    diagnostics.add(new MlogDiagnostic(WARNING, line.line, line.column,
                        "More than " + DRAW_BUFFER_LIMIT + " draw instructions without drawflush"));
                    warnedDraw = true;
                }
            }else if("drawflush".equals(op)){
                drawStreak = 0;
                warnedDraw = false;
            }
        }

        for(MlogLexer.Line line : instructions){
            if(line.tokens.size() < 2 || !"jump".equals(line.tokens.get(0))) continue;
            String token = line.tokens.get(1);
            Integer target;
            try{
                target = Integer.parseInt(token);
            }catch(NumberFormatException ignored){
                target = source.labels.get(token);
            }
            if(target == null){
                diagnostics.add(new MlogDiagnostic(ERROR, line.line, line.column, "Undefined jump label '" + token + "'"));
            }else if(target >= 0 && target <= line.instructionIndex && !hasWaitInRange(waitIndices, target, line.instructionIndex)){
                // Compiled LogicSugar contains many finite generator loops (for/unit tables) whose
                // tight back-jumps are intentional; only flag explicit unconditional loops there.
                boolean warn = !compiledFromSugar
                    || (isUnconditionalJump(line) && !isInternalSugarLoopTarget(token));
                if(warn){
                    diagnostics.add(new MlogDiagnostic(WARNING, line.line, line.column, "Backward jump has no wait instruction in its loop body"));
                }
            }
        }
    }

    private static boolean isUnconditionalJump(MlogLexer.Line line){
        return line != null && line.tokens.size() >= 3 && "always".equals(line.tokens.get(2));
    }

    private static boolean isInternalSugarLoopTarget(String token){
        if(token == null || !token.startsWith("__ls_")) return false;
        return token.startsWith("__ls_up_")
            || token.startsWith("__ls_ub_")
            || token.contains("_for_check_")
            || token.contains("_for_body_")
            || token.contains("_for_continue_")
            || token.contains("_ub_");
    }

    private static boolean hasWaitInRange(List<Integer> waitIndices, int start, int end){
        for(int idx : waitIndices){
            if(idx >= start && idx <= end) return true;
        }
        return false;
    }
}
