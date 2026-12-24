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
    void detectsCodeViewAndValidatorRejectsIt(){
        String py = "u-sql = unitpool(10)\ndef recover():\n  for i in range(0, 10):\n    ubind(@flare)\n";
        assertTrue(SugarBridge.looksLikeCodeView(py));
        assertTrue(SugarBridge.looksLikeCodeView("let x = Math.floor(a / b);"));
        assertFalse(SugarBridge.looksLikeCodeView("funcdef recover ~ 0\nset a 1\nblockend"));
        assertFalse(SugarBridge.looksLikeCodeView("whilebegin x always false 0\nset a 1\nblockend"));
        assertFalse(SugarBridge.looksLikeCodeView("set a 1\nop add a a 1\nend"));

        MlogValidationResult result = new MlogValidator().validate(py, false);
        assertTrue(result.hasErrors());
        assertTrue(result.diagnostics.get(0).message.contains("code-view"), result.diagnostics.toString());
    }

    @Test
    void validatorWarnsOnTightCompiledSugarLoop(){
        SugarBridge.setTestHooks(Boolean.TRUE, sugar -> SugarBridge.CompileResult.success("loop:\njump loop always 0 0"));
        MlogValidationResult result = new MlogValidator().validate("whilebegin x always false 0\nblockend", false);
        assertFalse(result.hasErrors(), result.diagnostics.toString());
        assertEquals(1, result.warningCount());
        assertTrue(result.diagnostics.get(0).message.contains("Backward jump"));
    }

    @Test
    void codeViewConversionFailsCleanlyWhenLogicSugarIsUnavailable(){
        SugarBridge.CodeViewResult result = SugarBridge.codeViewToSugar("def x():\n  break", "python", false, null);
        assertFalse(result.ok);
        assertFalse(result.error.isEmpty());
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
