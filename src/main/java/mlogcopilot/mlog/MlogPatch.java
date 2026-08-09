package mlogcopilot.mlog;

import mlogcopilot.util.Hashing;

public final class MlogPatch{
    public final String processorId;
    public final String baseCodeHash;
    public final int statementStart;
    public final int statementEnd;
    public final String replacement;

    public MlogPatch(String processorId, String baseCodeHash, int statementStart, int statementEnd, String replacement){
        this.processorId = processorId == null ? "" : processorId;
        this.baseCodeHash = baseCodeHash == null ? "" : baseCodeHash;
        this.statementStart = Math.max(0, statementStart);
        this.statementEnd = Math.max(this.statementStart, statementEnd);
        this.replacement = replacement == null ? "" : replacement;
    }

    public boolean matches(String currentCode){
        return baseCodeHash.equals(Hashing.sha256(currentCode == null ? "" : currentCode));
    }

    public String apply(String currentCode){
        if(!matches(currentCode)) throw new IllegalStateException("Processor code changed while the request was running");
        String source = currentCode == null ? "" : currentCode;
        String[] lines = source.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        if(statementStart > lines.length || statementEnd > lines.length) throw new IllegalArgumentException("Patch range is outside the processor code");
        StringBuilder result = new StringBuilder();
        for(int i = 0; i < statementStart; i++){
            if(i > 0) result.append('\n');
            result.append(lines[i]);
        }
        if(result.length() > 0 && replacement.length() > 0) result.append('\n');
        result.append(replacement);
        for(int i = statementEnd; i < lines.length; i++){
            if(result.length() > 0) result.append('\n');
            result.append(lines[i]);
        }
        return result.toString();
    }
}
