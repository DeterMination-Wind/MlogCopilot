package mlogcopilot.mlog;

import arc.util.serialization.JsonValue;
import mlogcopilot.llm.JsonSupport;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;

import static org.junit.jupiter.api.Assertions.*;

final class MlogSimulatorTest{
    @Test
    void unitOpsAreMarkedPartialAndNotVerified(){
        String code = "loop:\nubind @flare\nsensor f @unit @flag\njump loop always 0 0";
        JsonValue result = MlogSimulator.simulate(code, false, 40, new LinkedHashMap<>());
        assertTrue(result.getBoolean("ok"), JsonSupport.json(result));
        assertTrue(result.getBoolean("partial"));
        assertFalse(result.getBoolean("verified"));
        assertTrue(result.getBoolean("reachedStepCap"));
        assertEquals(40, result.getInt("stepsRun"));
        assertTrue(result.getString("warning").contains("stubbed"));
        assertTrue(result.get("skippedOps").size >= 2);
        assertFalse(String.valueOf(result.get("skippedOps")).contains("Jump"));
    }

    @Test
    void rejectsCodeViewSourceWithClearError(){
        JsonValue result = MlogSimulator.simulate("def recover():\n  break", false, 10, new LinkedHashMap<>());
        assertFalse(result.getBoolean("ok"));
        assertTrue(result.getString("error").contains("code-view"));
    }

    @Test
    void pureCpuSandboxMarksVerificationStateAndStepCap(){
        JsonValue result = MlogSimulator.simulate("op add x 2 3\nprint x", false, 2, new LinkedHashMap<>());
        assertTrue(result.getBoolean("ok"), JsonSupport.json(result));
        assertFalse(result.getBoolean("partial"));
        assertTrue(result.getBoolean("reachedStepCap"));
        assertFalse(result.getBoolean("verified"));
        assertTrue(result.getString("warning").contains("maxSteps"));
        assertEquals("5", result.getString("printBuffer"));
        assertFalse(result.has("skippedOps"));
    }
}
