package mlogcopilot.mlog;

import arc.Core;
import mindustry.Vars;
import mindustry.logic.LAssembler;
import mindustry.logic.LExecutor;
import mindustry.logic.LStatement;
import mindustry.logic.LStatements.InvalidStatement;

import java.nio.charset.StandardCharsets;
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

    /** Worker thread entry point. Mindustry's LParser uses shared token and jump buffers. */
    public MlogValidationResult validateInGame(String code, boolean privileged, Set<String> linkNames){
        if(Thread.currentThread().isInterrupted()) throw new CancellationException();
        if(Core.app == null) return validate(code, privileged, null, linkNames);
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
        if(code.length() > MAX_SOURCE_BYTES || code.getBytes(StandardCharsets.UTF_8).length > MAX_SOURCE_BYTES){
            diagnostics.add(new MlogDiagnostic(ERROR, 0, 1, "Source exceeds " + MAX_SOURCE_BYTES + " UTF-8 bytes"));
            return new MlogValidationResult(code, 0, diagnostics);
        }
        MlogLexer.Source scanned = MlogLexer.scan(code);
        int used = scanned.instructionCount;
        int limit = Math.min(1000, knowledge == null ? LExecutor.maxInstructions : knowledge.maxInstructions);
        if(used == 0) diagnostics.add(new MlogDiagnostic(ERROR, 0, 1, "No executable instructions"));
        if(used > limit) diagnostics.add(new MlogDiagnostic(ERROR, 0, 1, "Instruction count " + used + " exceeds " + limit));
        if(scanned.labelCount > MAX_LABELS){
            diagnostics.add(new MlogDiagnostic(ERROR, 0, 1, "Label count " + scanned.labelCount + " exceeds " + MAX_LABELS));
        }
        // LParser silently truncates at the instruction limit. Never accept that prefix.
        if(!diagnostics.isEmpty()) return new MlogValidationResult(code, used, diagnostics);

        List<MlogLexer.Line> instructions = new ArrayList<>(used);
        Set<String> labels = new HashSet<>();
        for(MlogLexer.Line line : scanned.lines){
            if(line.isInstruction()){
                instructions.add(line);
            }else if(!labels.add(line.label)){
                diagnostics.add(new MlogDiagnostic(ERROR, line.line, line.column, "Duplicate jump label '" + line.label + "'"));
            }
        }
        checkJumps(scanned, instructions, diagnostics);
        if(linkNames != null){
            for(LinkReport.Use use : LinkReport.inspect(scanned, Collections.emptyMap())){
                if(use.status.equals("runtime") || linkNames.contains(use.name) || !use.name.matches("[a-zA-Z_][a-zA-Z0-9_-]*[0-9]")) continue;
                diagnostics.add(new MlogDiagnostic(WARNING, use.line.line, use.line.column, "Unverified " + use.kind + " link '" + use.name + "'"));
            }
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
        return new MlogValidationResult(code, used, diagnostics);
    }

    private void checkJumps(MlogLexer.Source source, List<MlogLexer.Line> instructions, List<MlogDiagnostic> diagnostics){
        int lastWait = -1;
        for(MlogLexer.Line line : instructions){
            if("wait".equals(line.tokens.get(0))) lastWait = line.instructionIndex;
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
            }else if(target > lastWait && target <= line.instructionIndex){
                diagnostics.add(new MlogDiagnostic(WARNING, line.line, line.column, "Backward jump has no wait instruction in its loop body"));
            }
        }
    }
}
