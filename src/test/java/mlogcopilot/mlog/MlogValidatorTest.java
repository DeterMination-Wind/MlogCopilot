package mlogcopilot.mlog;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class MlogValidatorTest{
    @Test
    void delegatesSyntaxAndLabelResolutionToMindustry(){
        MlogValidator validator = new MlogValidator();
        assertFalse(validator.validate("set a 1\nprint a\nwait 1\n", false).hasErrors());
        assertTrue(validator.validate("jump missing always 0 0\n", false).hasErrors());
    }

    @Test
    void blocksPrivilegedInstructionsOnNormalProcessors(){
        assertTrue(new MlogValidator().validate("setblock block @air 1 1 @derelict 0\n", false).hasErrors());
    }
}
