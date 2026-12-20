package mlogcopilot.mlog;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class MlogValidationResult{
    public final String source;
    public final String compiledCode;
    public final int instructionCount;
    public final List<MlogDiagnostic> diagnostics;

    public MlogValidationResult(String source, int instructionCount, List<MlogDiagnostic> diagnostics){
        this(source, source, instructionCount, diagnostics);
    }

    public MlogValidationResult(String source, String compiledCode, int instructionCount, List<MlogDiagnostic> diagnostics){
        this.source = source == null ? "" : source;
        this.compiledCode = compiledCode == null ? this.source : compiledCode;
        this.instructionCount = Math.max(0, instructionCount);
        this.diagnostics = Collections.unmodifiableList(new ArrayList<MlogDiagnostic>(diagnostics == null ? Collections.<MlogDiagnostic>emptyList() : diagnostics));
    }

    public boolean hasErrors(){
        for(MlogDiagnostic diagnostic : diagnostics){
            if(diagnostic.severity == MlogDiagnostic.Severity.ERROR) return true;
        }
        return false;
    }

    public int errorCount(){
        int result = 0;
        for(MlogDiagnostic diagnostic : diagnostics){
            if(diagnostic.severity == MlogDiagnostic.Severity.ERROR) result++;
        }
        return result;
    }

    public int warningCount(){
        int result = 0;
        for(MlogDiagnostic diagnostic : diagnostics){
            if(diagnostic.severity == MlogDiagnostic.Severity.WARNING) result++;
        }
        return result;
    }
}
