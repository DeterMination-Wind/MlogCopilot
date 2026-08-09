package mlogcopilot.mlog;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class MlogBlock{
    public enum Kind{
        SEQUENCE,
        RAW,
        IF,
        WHILE,
        FOR,
        BREAK,
        CONTINUE,
        LABEL
    }

    public final Kind kind;
    public final List<MlogBlock> children;
    public final List<MlogInstruction> instructions;
    public final String condition;
    public final String initializer;
    public final String update;
    public final String label;
    public final MlogBlock elseBlock;

    private MlogBlock(Kind kind, List<MlogBlock> children, List<MlogInstruction> instructions, String condition, String initializer, String update, String label, MlogBlock elseBlock){
        this.kind = kind;
        this.children = Collections.unmodifiableList(new ArrayList<MlogBlock>(children == null ? Collections.<MlogBlock>emptyList() : children));
        this.instructions = Collections.unmodifiableList(new ArrayList<MlogInstruction>(instructions == null ? Collections.<MlogInstruction>emptyList() : instructions));
        this.condition = condition == null ? "" : condition;
        this.initializer = initializer == null ? "" : initializer;
        this.update = update == null ? "" : update;
        this.label = label == null ? "" : label;
        this.elseBlock = elseBlock;
    }

    public static MlogBlock sequence(List<MlogBlock> blocks){
        return new MlogBlock(Kind.SEQUENCE, blocks, null, "", "", "", "", null);
    }

    public static MlogBlock raw(MlogInstruction instruction){
        List<MlogInstruction> values = new ArrayList<MlogInstruction>();
        if(instruction != null) values.add(instruction);
        return new MlogBlock(Kind.RAW, null, values, "", "", "", "", null);
    }

    public static MlogBlock raw(List<MlogInstruction> instructions){
        return new MlogBlock(Kind.RAW, null, instructions, "", "", "", "", null);
    }

    public static MlogBlock ifBlock(String condition, MlogBlock whenTrue, MlogBlock whenFalse){
        List<MlogBlock> values = new ArrayList<MlogBlock>();
        if(whenTrue != null) values.add(whenTrue);
        return new MlogBlock(Kind.IF, values, null, condition, "", "", "", whenFalse);
    }

    public static MlogBlock whileBlock(String condition, MlogBlock body){
        return new MlogBlock(Kind.WHILE, body == null ? null : Collections.singletonList(body), null, condition, "", "", "", null);
    }

    public static MlogBlock forBlock(String initializer, String condition, String update, MlogBlock body){
        return new MlogBlock(Kind.FOR, body == null ? null : Collections.singletonList(body), null, condition, initializer, update, "", null);
    }

    public static MlogBlock breakBlock(){
        return new MlogBlock(Kind.BREAK, null, null, "", "", "", "", null);
    }

    public static MlogBlock continueBlock(){
        return new MlogBlock(Kind.CONTINUE, null, null, "", "", "", "", null);
    }

    public static MlogBlock label(String name){
        return new MlogBlock(Kind.LABEL, null, null, "", "", "", name, null);
    }
}
