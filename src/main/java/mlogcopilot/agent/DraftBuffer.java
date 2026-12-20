package mlogcopilot.agent;

import mlogcopilot.mlog.MlogPatch;
import mlogcopilot.mlog.MlogValidationResult;
import mlogcopilot.mlog.MlogValidator;
import mlogcopilot.util.Hashing;

import java.util.Set;

/**
 * Per-run mutable code draft buffer enabling surgical in-loop editing (edit_draft / set_draft /
 * get_draft / validate_draft) without forcing the model to regurgitate the entire program on every turn.
 */
final class DraftBuffer{
    private String code;
    private int revision;
    private boolean modified;
    private MlogValidationResult lastValidation;

    DraftBuffer(String initialCode){
        this.code = initialCode == null ? "" : initialCode.replace("\r\n", "\n").replace('\r', '\n');
    }

    String code(){ return code; }
    int revision(){ return revision; }
    boolean isModified(){ return modified; }
    String hash(){ return Hashing.sha256(code); }
    MlogValidationResult lastValidation(){ return lastValidation; }

    String[] lines(){
        if(code.isEmpty()) return new String[0];
        return code.split("\n", -1);
    }

    int lineCount(){
        return lines().length;
    }

    MlogValidationResult set(String nextCode, boolean privileged, Set<String> links){
        String normalized = nextCode == null ? "" : nextCode.replace("\r\n", "\n").replace('\r', '\n').trim();
        this.code = normalized;
        this.revision++;
        this.modified = true;
        return validate(privileged, links);
    }

    MlogValidationResult applyPatch(int startLine, int endLine, String replacement, String baseHash, boolean privileged, Set<String> links){
        if(startLine < 1) throw new IllegalArgumentException("startLine must be >= 1");
        if(endLine < startLine - 1) throw new IllegalArgumentException("endLine must be >= startLine - 1");
        int zeroStart = startLine - 1;
        int zeroEnd = endLine;
        String expectedHash = (baseHash == null || baseHash.trim().isEmpty()) ? hash() : baseHash.trim();
        MlogPatch patch = new MlogPatch("", expectedHash, zeroStart, zeroEnd, replacement);
        this.code = patch.apply(this.code);
        this.revision++;
        this.modified = true;
        return validate(privileged, links);
    }

    MlogValidationResult validate(boolean privileged, Set<String> links){
        this.lastValidation = new MlogValidator().validateInGame(this.code, privileged, links);
        return this.lastValidation;
    }
}
