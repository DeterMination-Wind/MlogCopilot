package mlogcopilot.mlog;

import mindustry.logic.LAssembler;
import mindustry.logic.LStatement;
import mindustry.logic.LStatements.InvalidStatement;
import mindustry.logic.LExecutor;
import mindustry.Vars;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class MlogValidator{
    public MlogValidationResult validate(String source, boolean privileged){
        return validate(source, privileged, MlogKnowledgeBase.generate(), null);
    }

    public MlogValidationResult validate(String source, boolean privileged, MlogKnowledgeBase knowledge, Set<String> linkNames){
        String code = source == null ? "" : source;
        List<MlogDiagnostic> diagnostics = new ArrayList<MlogDiagnostic>();
        MlogLexer.Source scanned = MlogLexer.scan(code);
        checkLabels(scanned, diagnostics);
        checkJumps(scanned, diagnostics);
        checkLoops(scanned, diagnostics);
        checkLinks(scanned, diagnostics, linkNames);

        int instructionCount = 0;
        try{
            arc.struct.Seq<LStatement> statements = LAssembler.read(code, privileged);
            instructionCount = statements.size;
            for(int i = 0; i < statements.size; i++){
                LStatement statement = statements.get(i);
                if(statement instanceof InvalidStatement){
                    MlogLexer.Line line = lineForInstruction(scanned, i);
                    diagnostics.add(new MlogDiagnostic(MlogDiagnostic.Severity.ERROR, line == null ? 0 : line.line, 1, "Mindustry rejected this instruction"));
                }else if(!privileged && statement.privileged()){
                    MlogLexer.Line line = lineForInstruction(scanned, i);
                    diagnostics.add(new MlogDiagnostic(MlogDiagnostic.Severity.ERROR, line == null ? 0 : line.line, 1, "Instruction '" + statement.name() + "' requires a privileged/world processor"));
                }
            }
            // LAssembler.build() resolves runtime logic variables. They are available in-game,
            // but are intentionally absent in a headless unit-test JVM.
            if(Vars.logicVars != null) LAssembler.assemble(code, privileged);
        }catch(Throwable error){
            diagnostics.add(new MlogDiagnostic(MlogDiagnostic.Severity.ERROR, 0, 1, error.getMessage() == null ? "Mindustry could not compile this code" : error.getMessage()));
        }

        int max = knowledge == null ? LExecutor.maxInstructions : knowledge.maxInstructions;
        if(instructionCount > max){
            diagnostics.add(new MlogDiagnostic(MlogDiagnostic.Severity.ERROR, 0, 1, "Instruction count " + instructionCount + " exceeds LExecutor.maxInstructions=" + max));
        }
        return new MlogValidationResult(code, instructionCount, diagnostics);
    }

    private void checkLabels(MlogLexer.Source source, List<MlogDiagnostic> diagnostics){
        Set<String> seen = new HashSet<String>();
        for(MlogLexer.Line line : source.lines){
            if(!line.isLabel()) continue;
            if(!seen.add(line.label)){
                diagnostics.add(new MlogDiagnostic(MlogDiagnostic.Severity.ERROR, line.line, 1, "Duplicate jump label '" + line.label + "'"));
            }
        }
    }

    private void checkJumps(MlogLexer.Source source, List<MlogDiagnostic> diagnostics){
        for(MlogLexer.Line line : source.lines){
            if(line.tokens.size() < 2 || !"jump".equals(line.tokens.get(0))) continue;
            String target = line.tokens.get(1);
            try{
                Integer.parseInt(target);
            }catch(NumberFormatException ignored){
                if(!source.labels.containsKey(target)){
                    diagnostics.add(new MlogDiagnostic(MlogDiagnostic.Severity.ERROR, line.line, 1, "Undefined jump label '" + target + "'"));
                }
            }
        }
    }

    private void checkLoops(MlogLexer.Source source, List<MlogDiagnostic> diagnostics){
        for(MlogLexer.Line line : source.lines){
            if(line.tokens.size() < 2 || !"jump".equals(line.tokens.get(0))) continue;
            Integer target = source.labels.get(line.tokens.get(1));
            if(target == null) continue;
            if(target <= line.instructionIndex){
                boolean wait = false;
                for(MlogLexer.Line candidate : source.lines){
                    if(candidate.instructionIndex >= target && candidate.instructionIndex <= line.instructionIndex && candidate.tokens.contains("wait")){
                        wait = true;
                        break;
                    }
                }
                if(!wait){
                    diagnostics.add(new MlogDiagnostic(MlogDiagnostic.Severity.WARNING, line.line, 1, "Backward jump has no wait instruction in its loop body"));
                }
            }
        }
    }

    private void checkLinks(MlogLexer.Source source, List<MlogDiagnostic> diagnostics, Set<String> linkNames){
        if(linkNames == null) return;
        for(MlogLexer.Line line : source.lines){
            for(int i = 1; i < line.tokens.size(); i++){
                String token = line.tokens.get(i);
                if(token.startsWith("@link")) continue;
                if(token.matches("[A-Za-z_][A-Za-z0-9_-]*[0-9]+") && !linkNames.contains(token)){
                    diagnostics.add(new MlogDiagnostic(MlogDiagnostic.Severity.WARNING, line.line, 1, "Link name '" + token + "' is not present on this processor"));
                }
            }
        }
    }

    private MlogLexer.Line lineForInstruction(MlogLexer.Source source, int instructionIndex){
        for(MlogLexer.Line line : source.lines){
            if(line.isInstruction() && line.instructionIndex == instructionIndex) return line;
        }
        return null;
    }
}
