package mlogcopilot.mlog;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class SugarBridgeTest{
    @AfterEach
    void tearDown(){
        SugarBridge.setTestHooks(null, null);
    }

    @Test
    void detectsLogicSugarStatementsAndIgnoresVanillaMlog(){
        assertTrue(SugarBridge.containsSugar("unitfor 4 @poly u 0\n  ucontrol move @thisx @thisy 0 0 0\nblockend"));
        assertTrue(SugarBridge.containsSugar("unitbind @flare u\nunitfree u"));
        assertTrue(SugarBridge.containsSugar("unitpool squad 4 unit\nunitpoolop squad bind 0 ~ ~"));
        assertTrue(SugarBridge.containsSugar("ifbegin x lessThan 10 0\n  set x 10\nblockend"));
        assertTrue(SugarBridge.containsSugar("printfmt \"HP: {hp}\""));

        assertFalse(SugarBridge.containsSugar("set x 1\nop add x x 1\nubind @poly\nend"));
        assertFalse(SugarBridge.containsSugar("dx = tx - @thisx"));
        assertFalse(SugarBridge.containsSugar("# comment: unitfor is mentioned in a comment\nset a 0\nend"));
    }

    @Test
    void validatorRejectsSugarWhenLogicSugarModIsMissing(){
        SugarBridge.setTestHooks(Boolean.FALSE, null);
        MlogValidationResult result = new MlogValidator().validate("unitbind @poly u\nend", false);
        assertTrue(result.hasErrors());
        assertTrue(result.diagnostics.get(0).message.contains("LogicSugar"));
    }

    @Test
    void validatorCompilesAndValidatesSugarWhenAvailable(){
        SugarBridge.setTestHooks(Boolean.TRUE, sugar -> SugarBridge.CompileResult.success(
            "ubind @poly\nset u @unit\nend"
        ));
        MlogValidationResult ok = new MlogValidator().validate("unitbind @poly u\nend", false);
        assertFalse(ok.hasErrors(), "Unexpected diagnostics: " + ok.diagnostics);
        assertEquals(3, ok.instructionCount);

        SugarBridge.setTestHooks(Boolean.TRUE, sugar -> SugarBridge.CompileResult.failure("Unmatched blockend at line 2"));
        MlogValidationResult bad = new MlogValidator().validate("unitbind @poly u\nblockend", false);
        assertTrue(bad.hasErrors());
        assertTrue(bad.diagnostics.get(0).message.contains("Unmatched blockend"));
    }
}
