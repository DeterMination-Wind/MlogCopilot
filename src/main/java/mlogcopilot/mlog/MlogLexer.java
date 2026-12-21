package mlogcopilot.mlog;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Source positions and statement counting adapted from MlogCli ProgramText (GPLv3).
 * A physical line can hold several statements. LParser still decides syntax.
 */
public final class MlogLexer{
    private MlogLexer(){
    }

    public static final class Line{
        public final int line;
        public final int column;
        public final String source;
        public final List<String> tokens;
        public final String label;
        public final boolean labelLine;
        public final int instructionIndex;

        private Line(int line, int column, String source, List<String> tokens, String label, boolean labelLine, int instructionIndex){
            this.line = line;
            this.column = column;
            this.source = source;
            this.tokens = Collections.unmodifiableList(tokens);
            this.label = label;
            this.labelLine = labelLine;
            this.instructionIndex = instructionIndex;
        }

        public boolean isLabel(){
            return labelLine;
        }

        public boolean isInstruction(){
            return !tokens.isEmpty() && !labelLine;
        }
    }

    public static final class Source{
        public final List<Line> lines;
        public final Map<String, Integer> labels;
        public final int instructionCount;
        public final int labelCount;

        private Source(List<Line> lines, Map<String, Integer> labels, int instructionCount){
            this.lines = Collections.unmodifiableList(lines);
            this.labels = Collections.unmodifiableMap(labels);
            this.instructionCount = instructionCount;
            this.labelCount = lines.size() - instructionCount;
        }
    }

    public static Source scan(String source){
        String normalized = source == null ? "" : source.replace("\r\n", "\n").replace('\r', '\n');
        String[] rows = normalized.split("\n", -1);
        List<Line> lines = new ArrayList<>();
        Map<String, Integer> labels = new LinkedHashMap<>();
        int instruction = 0;
        for(int row = 0; row < rows.length; row++){
            String text = rows[row];
            int start = 0;
            List<String> words = new ArrayList<>();
            for(int i = 0; i <= text.length();){
                char ch = i == text.length() ? '#' : text.charAt(i);
                if(ch == '#' || ch == ';'){
                    if(!words.isEmpty()){
                        String first = words.get(0);
                        boolean isLabel = words.size() == 1 && first.endsWith(":");
                        String label = isLabel ? first.substring(0, first.length() - 1) : "";
                        Line line = new Line(row + 1, start + 1, text.substring(start, i), words, label, isLabel, instruction);
                        lines.add(line);
                        if(line.isLabel()){
                            if(!labels.containsKey(label)) labels.put(label, instruction);
                        }else{
                            instruction++;
                        }
                        words = new ArrayList<>();
                    }
                    if(ch == '#') break;
                    i++;
                }else if(ch == ' ' || ch == '\t'){
                    i++;
                }else{
                    int token = i++;
                    if(words.isEmpty()) start = token;
                    if(ch == '"'){
                        while(i < text.length()){
                            char next = text.charAt(i++);
                            if(next == '"') break;
                            if(next == '\\' && i < text.length()) i++;
                        }
                    }else{
                        while(i < text.length() && " \t;#\"".indexOf(text.charAt(i)) < 0) i++;
                    }
                    words.add(text.substring(token, i));
                }
            }
        }
        return new Source(lines, labels, instruction);
    }

    /** Tokens of the first statement, preserving the original single-instruction API. */
    public static List<String> tokenize(String source){
        Source parsed = scan(source);
        return parsed.lines.isEmpty() ? Collections.emptyList() : parsed.lines.get(0).tokens;
    }
}
