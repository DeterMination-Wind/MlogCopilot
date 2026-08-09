package mlogcopilot.mlog;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

public class MlogLowererTest{
    @Test
    void lowersNestedControlFlowToLabelsAndJumps(){
        MlogProgram program = new MlogProgram()
            .add(MlogBlock.raw(MlogInstruction.of("set", "flag", "1")))
            .add(MlogBlock.whileBlock("flag", MlogBlock.sequence(java.util.Arrays.asList(
                MlogBlock.ifBlock("flag", MlogBlock.raw(MlogInstruction.of("print", "flag")), MlogBlock.raw(MlogInstruction.of("set", "flag", "0"))),
                MlogBlock.continueBlock()
            ))));
        String source = program.lower();
        assertTrue(source.contains("__mlogcopilot_while_"));
        assertTrue(source.contains("jump __mlogcopilot_"));
        assertTrue(source.contains("print flag"));
    }
}
