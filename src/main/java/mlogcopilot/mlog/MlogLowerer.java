package mlogcopilot.mlog;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

public final class MlogLowerer{
    private final List<String> output = new ArrayList<String>();
    private final Deque<String> breakLabels = new ArrayDeque<String>();
    private final Deque<String> continueLabels = new ArrayDeque<String>();
    private int labelCounter;

    public String lower(MlogProgram program){
        output.clear();
        breakLabels.clear();
        continueLabels.clear();
        labelCounter = 0;
        if(program != null){
            for(MlogBlock block : program.blocks()) lowerBlock(block);
        }
        StringBuilder result = new StringBuilder();
        for(String line : output) result.append(line).append('\n');
        return result.toString();
    }

    private void lowerBlock(MlogBlock block){
        if(block == null) return;
        switch(block.kind){
            case SEQUENCE:
                for(MlogBlock child : block.children) lowerBlock(child);
                break;
            case RAW:
                for(MlogInstruction instruction : block.instructions) output.add(instruction.toSource());
                break;
            case LABEL:
                output.add(block.label + ":");
                break;
            case IF:
                lowerIf(block);
                break;
            case WHILE:
                lowerWhile(block);
                break;
            case FOR:
                lowerFor(block);
                break;
            case BREAK:
                if(!breakLabels.isEmpty()) output.add(MlogInstruction.of("jump", breakLabels.peek(), "always", "0", "0").toSource());
                break;
            case CONTINUE:
                if(!continueLabels.isEmpty()) output.add(MlogInstruction.of("jump", continueLabels.peek(), "always", "0", "0").toSource());
                break;
        }
    }

    private void lowerIf(MlogBlock block){
        String elseLabel = label("else");
        String endLabel = label("endif");
        output.add(MlogInstruction.of("jump", elseLabel, "equal", block.condition, "0").toSource());
        if(!block.children.isEmpty()) lowerBlock(block.children.get(0));
        if(block.elseBlock != null){
            output.add(MlogInstruction.of("jump", endLabel, "always", "0", "0").toSource());
            output.add(elseLabel + ":");
            lowerBlock(block.elseBlock);
            output.add(endLabel + ":");
        }else{
            output.add(elseLabel + ":");
        }
    }

    private void lowerWhile(MlogBlock block){
        String start = label("while");
        String end = label("endwhile");
        output.add(start + ":");
        output.add(MlogInstruction.of("jump", end, "equal", block.condition, "0").toSource());
        breakLabels.push(end);
        continueLabels.push(start);
        if(!block.children.isEmpty()) lowerBlock(block.children.get(0));
        continueLabels.pop();
        breakLabels.pop();
        output.add(MlogInstruction.of("jump", start, "always", "0", "0").toSource());
        output.add(end + ":");
    }

    private void lowerFor(MlogBlock block){
        if(block.initializer.length() > 0) output.add(block.initializer);
        String start = label("for");
        String update = label("update");
        String end = label("endfor");
        output.add(start + ":");
        if(block.condition.length() > 0) output.add(MlogInstruction.of("jump", end, "equal", block.condition, "0").toSource());
        breakLabels.push(end);
        continueLabels.push(update);
        if(!block.children.isEmpty()) lowerBlock(block.children.get(0));
        continueLabels.pop();
        breakLabels.pop();
        output.add(update + ":");
        if(block.update.length() > 0) output.add(block.update);
        output.add(MlogInstruction.of("jump", start, "always", "0", "0").toSource());
        output.add(end + ":");
    }

    private String label(String prefix){
        return "__mlogcopilot_" + prefix + "_" + labelCounter++;
    }
}
