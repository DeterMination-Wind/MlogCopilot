package mlogcopilot.mlog;

import mlogcopilot.util.Hashing;

import java.util.ArrayList;
import java.util.List;

public final class MlogPatch{
    private static final int MAX_RESULT_CHARS = 256 * 1024;
    private static final int MAX_RESULT_LINES = 4000;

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
        String source = currentCode == null ? "" : currentCode.replace("\r\n", "\n").replace('\r', '\n');
        List<String> lines = new ArrayList<>();
        if(!source.isEmpty()){
            String[] split = source.split("\n", -1);
            for(String s : split) lines.add(s);
        }
        int start = statementStart;
        int end = statementEnd;
        // Allow [0, 1) on an empty source for backwards compatibility with callers treating "" as 1 empty line
        if(lines.isEmpty() && start == 0 && end == 1) end = 0;
        if(start > lines.size() || end > lines.size()){
            throw new IllegalArgumentException("Patch range [" + start + ", " + end + ") is outside code line count " + lines.size());
        }
        List<String> result = new ArrayList<>(lines.size());
        for(int i = 0; i < start; i++) result.add(lines.get(i));
        String normRep = replacement.replace("\r\n", "\n").replace('\r', '\n');
        if(!normRep.isEmpty()){
            String[] repLines = normRep.split("\n", -1);
            for(String r : repLines) result.add(r);
        }
        for(int i = end; i < lines.size(); i++) result.add(lines.get(i));
        if(result.size() > MAX_RESULT_LINES){
            throw new IllegalArgumentException("Patched code exceeds maximum line count of " + MAX_RESULT_LINES);
        }
        StringBuilder out = new StringBuilder();
        for(int i = 0; i < result.size(); i++){
            if(i > 0) out.append('\n');
            out.append(result.get(i));
            if(out.length() > MAX_RESULT_CHARS){
                throw new IllegalArgumentException("Patched code exceeds maximum size of " + MAX_RESULT_CHARS + " chars");
            }
        }
        return out.toString();
    }
}
