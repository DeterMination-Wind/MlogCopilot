package mlogcopilot.mlog;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class MlogInstruction{
    public final String opcode;
    public final List<String> arguments;
    public final int sourceLine;

    public MlogInstruction(String opcode, List<String> arguments){
        this(opcode, arguments, 0);
    }

    public MlogInstruction(String opcode, List<String> arguments, int sourceLine){
        this.opcode = opcode == null ? "" : opcode;
        this.arguments = Collections.unmodifiableList(new ArrayList<String>(arguments == null ? Collections.<String>emptyList() : arguments));
        this.sourceLine = sourceLine;
    }

    public static MlogInstruction of(String opcode, String... arguments){
        List<String> values = new ArrayList<String>();
        if(arguments != null){
            Collections.addAll(values, arguments);
        }
        return new MlogInstruction(opcode, values);
    }

    public static MlogInstruction fromLine(MlogLexer.Line line){
        if(line == null || line.tokens.isEmpty() || line.isLabel()) return null;
        return new MlogInstruction(line.tokens.get(0), line.tokens.subList(1, line.tokens.size()), line.line);
    }

    public String toSource(){
        if(arguments.isEmpty()) return opcode;
        StringBuilder result = new StringBuilder(opcode);
        for(String argument : arguments){
            result.append(' ').append(argument);
        }
        return result.toString();
    }

    @Override
    public String toString(){
        return toSource();
    }
}
