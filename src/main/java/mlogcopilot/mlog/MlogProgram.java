package mlogcopilot.mlog;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class MlogProgram{
    private final List<MlogBlock> blocks = new ArrayList<MlogBlock>();

    public MlogProgram add(MlogBlock block){
        if(block != null) blocks.add(block);
        return this;
    }

    public List<MlogBlock> blocks(){
        return Collections.unmodifiableList(blocks);
    }

    public static MlogProgram nativeCode(String source){
        MlogProgram program = new MlogProgram();
        MlogLexer.Source scanned = MlogLexer.scan(source);
        for(MlogLexer.Line line : scanned.lines){
            if(line.isLabel()) program.add(MlogBlock.label(line.label));
            else{
                MlogInstruction instruction = MlogInstruction.fromLine(line);
                if(instruction != null) program.add(MlogBlock.raw(instruction));
            }
        }
        return program;
    }

    public String lower(){
        return new MlogLowerer().lower(this);
    }
}
