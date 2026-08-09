package mlogcopilot.mlog;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class MlogLexer{
    private MlogLexer(){
    }

    public static final class Line{
        public final int line;
        public final String source;
        public final List<String> tokens;
        public final String label;
        public final int instructionIndex;

        private Line(int line, String source, List<String> tokens, String label, int instructionIndex){
            this.line = line;
            this.source = source;
            this.tokens = Collections.unmodifiableList(tokens);
            this.label = label;
            this.instructionIndex = instructionIndex;
        }

        public boolean isLabel(){
            return label.length() > 0;
        }

        public boolean isInstruction(){
            return !tokens.isEmpty() && !isLabel();
        }
    }

    public static final class Source{
        public final List<Line> lines;
        public final Map<String, Integer> labels;
        public final int instructionCount;

        private Source(List<Line> lines, Map<String, Integer> labels, int instructionCount){
            this.lines = Collections.unmodifiableList(lines);
            this.labels = Collections.unmodifiableMap(labels);
            this.instructionCount = instructionCount;
        }
    }

    public static Source scan(String source){
        String normalized = source == null ? "" : source.replace("\r\n", "\n").replace('\r', '\n');
        String[] rawLines = normalized.split("\n", -1);
        List<Line> lines = new ArrayList<Line>();
        Map<String, Integer> labels = new LinkedHashMap<String, Integer>();
        int instructionIndex = 0;
        for(int i = 0; i < rawLines.length; i++){
            List<String> tokens = tokenize(rawLines[i]);
            String label = "";
            if(tokens.size() == 1 && tokens.get(0).endsWith(":")){
                label = tokens.get(0).substring(0, tokens.get(0).length() - 1);
                if(label.length() > 0 && !labels.containsKey(label)) labels.put(label, instructionIndex);
            }
            Line line = new Line(i + 1, rawLines[i], tokens, label, instructionIndex);
            lines.add(line);
            if(line.isInstruction()) instructionIndex++;
        }
        return new Source(lines, labels, instructionIndex);
    }

    public static List<String> tokenize(String source){
        if(source == null || source.length() == 0) return Collections.emptyList();
        List<String> tokens = new ArrayList<String>();
        int index = 0;
        while(index < source.length()){
            char c = source.charAt(index);
            if(c == '#') break;
            if(c == ';') break;
            if(c == ' ' || c == '\t'){
                index++;
                continue;
            }
            if(c == '"'){
                int start = index++;
                while(index < source.length()){
                    char current = source.charAt(index++);
                    if(current == '"') break;
                }
                tokens.add(source.substring(start, index));
                continue;
            }
            int start = index;
            while(index < source.length()){
                char current = source.charAt(index);
                if(current == ' ' || current == '\t' || current == '#' || current == ';') break;
                index++;
            }
            tokens.add(source.substring(start, index));
        }
        return tokens;
    }
}
