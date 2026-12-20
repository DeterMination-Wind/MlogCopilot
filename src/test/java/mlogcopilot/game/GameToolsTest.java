package mlogcopilot.game;

import arc.util.serialization.JsonValue;
import mlogcopilot.llm.JsonSupport;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static mlogcopilot.llm.JsonSupport.*;
import static org.junit.jupiter.api.Assertions.*;

class GameToolsTest{
    private final GameToolRegistry tools = new GameToolRegistry();

    @Test
    void advertisesRequiredCoordinatesAndReturnsActualErrors(){
        assertEquals(4, tools.get("inspect_region").schema().get("required").size);
        assertFalse(run("inspect_tile", object()).success);
        assertFalse(run("inspect_processor", object()).success);
        assertFalse(run("inspect_tile", parse("{\"x\":0,\"y\":0}")).success);
        assertFalse(run("inspect_tile", parse("{\"x\":0.5,\"y\":0}")).success);
        assertFalse(run("inspect_tile", parse("{\"x\":0,\"y\":0,\"unknown\":true}")).success);
    }

    @Test
    void boundsRegionWalkEvenWhenNoTileMatches(){
        JsonValue args = parse("{\"x\":0,\"y\":0,\"x2\":2147483647,\"y2\":2147483647}");
        ToolResult result = assertTimeoutPreemptively(Duration.ofSeconds(2), () -> run("inspect_region", args));
        assertTrue(result.success);
        assertTrue(result.data.getBoolean("outsideSnapshot"));
        assertEquals(0, result.data.get("tiles").size);
    }

    @Test
    void exposesSourceAnalysisAndParserDiagnostics(){
        JsonValue args = object();
        put(args, "code", "loop:;print 1;printflush message1;jump loop always 0 0");
        JsonValue report = run("analyze_mlog", args).data;
        assertEquals(3, report.getInt("instructions"));
        assertEquals(1, report.getInt("labels"));
        assertEquals(0, report.get("jumps").get(0).getInt("to"));
        assertTrue(report.get("jumps").get(0).getBoolean("backward"));
        assertEquals("unverified", run("check_mlog_links", args).data.get("uses").get(0).getString("status"));
        ToolResult validation = run("validate_mlog", args);
        assertTrue(validation.success, validation.text);
        assertTrue(validation.data.getBoolean("ok"), validation.text);
        assertTrue(validation.data.getInt("compressedBytes") > 0);
        assertFalse(run("validate_mlog", object()).success);
        assertFalse(run("validate_mlog", parse("{\"code\":\"bad_opcode\"}")).data.getBoolean("ok"));
    }

    @Test
    void boundsDetailedAnalysisAndPreservesOperationCounts(){
        JsonValue args = object();
        put(args, "code", "jump 0 always 0 0;".repeat(90));
        JsonValue report = run("analyze_mlog", args).data;
        assertEquals(32, report.get("jumps").size);
        assertEquals(90, report.get("operations").getInt("jump"));
        assertTrue(report.getBoolean("truncated"));
        args = object();
        put(args, "code", "bad;".repeat(40));
        JsonValue diagnosticReport = run("validate_mlog", args).data;
        assertEquals(20, diagnosticReport.get("diagnostics").size);
    }

    @Test
    void patchIsReadOnlyAndHashGuarded(){
        JsonValue args = object();
        put(args, "code", "set a 1\nprint a");
        put(args, "start", 0);
        put(args, "end", 1);
        put(args, "replacement", "set a 2");
        assertEquals("set a 2\nprint a", run("preview_mlog_patch", args).data.getString("preview"));
        put(args, "baseHash", "stale");
        assertFalse(run("preview_mlog_patch", args).success);
    }

    @Test
    void keepsTruncatedResultsParseable(){
        JsonValue args = object();
        put(args, "payload", "ab\"cd".repeat(4000));
        ToolResult response = ToolResult.ok(args);
        assertTrue(response.truncated);
        assertTrue(JsonSupport.parse(response.text).getBoolean("truncated"));
        assertTrue(response.text.length() <= 12000);
    }


    @Test
    void exposesInstructionSignaturesBuiltinsConstantsAndFilteredReference(){
        JsonValue full = run("get_mlog_reference", object()).data;
        assertTrue(full.get("instructions").has("ucontrol"));
        assertTrue(full.get("instructions").has("wait"));
        assertTrue(full.get("builtinVariables").has("@counter"));
        assertTrue(full.get("builtinVariables").has("@unit"));
        assertTrue(full.get("specialConstants").has("@ctrlProcessor"));
        assertTrue(full.get("ConditionOp").size >= 8);
        assertTrue(full.get("LUnitControl").size >= 15);

        JsonValue filtered = run("get_mlog_reference", parse("{\"query\":\"ubind\"}")).data;
        assertTrue(filtered.get("instructions").has("ubind"));
        assertTrue(filtered.get("notes").size >= 1);
    }

    private ToolResult run(String name, JsonValue args){
        return tools.execute(name, GameSnapshot.empty(), args);
    }
}
