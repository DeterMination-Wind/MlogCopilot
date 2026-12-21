package mlogcopilot;

import arc.util.serialization.JsonValue;
import mlogcopilot.agent.AgentRunner;
import mlogcopilot.game.GameToolRegistry;
import mlogcopilot.llm.JsonSupport;
import mlogcopilot.llm.LlmEvent;
import mlogcopilot.llm.ModelLimits;
import mlogcopilot.llm.OpenAIJson;
import mlogcopilot.llm.LlmRequest;
import mlogcopilot.llm.ProviderCapabilities;
import mlogcopilot.mlog.MlogLexer;
import mlogcopilot.mlog.MlogSimulator;
import mlogcopilot.ui.DiffUtil;
import mlogcopilot.ui.DraftStore;
import mlogcopilot.util.TextUtil;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class DebateHardeningTest{

    @Test
    void androidMinSdk14StaticLintAcrossMainJava() throws Exception{
        Path mainJava = Paths.get("src/main/java");
        assertTrue(Files.isDirectory(mainJava), "src/main/java must exist");
        List<String> forbidden = Arrays.asList(
            "Comparator.comparing",
            "Double.isFinite",
            "Float.isFinite",
            "StandardCharsets",
            "java.time.",
            "Map.getOrDefault",
            "List.of(",
            "Set.of(",
            "Map.of(",
            ".isBlank(",
            "java.util.function.",
            "java.util.stream.",
            "java.util.Optional",
            "java.util.Base64",
            "String.join(",
            ".computeIfAbsent(",
            ".removeIf("
        );
        try(Stream<Path> walk = Files.walk(mainJava)){
            walk.filter(p -> p.toString().endsWith(".java")).forEach(path -> {
                try{
                    String content = new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
                    for(String token : forbidden){
                        assertFalse(content.contains(token),
                            "Forbidden Android API 24+ token '" + token + "' found in " + path);
                    }
                }catch(Exception e){
                    fail("Failed reading " + path + ": " + e.getMessage());
                }
            });
        }
    }

    @Test
    void mlogSimulatorPureCpuSandboxStubsWorldAndUnitOps(){
        String code = "set a 7\nop add b a 5\nprint b\nubind @flare\nucontrol move 10 20 0 0 0\nstop";
        JsonValue result = MlogSimulator.simulate(code, true, 50, null);
        assertTrue(result.getBoolean("ok"), "Pure CPU + stubbed unit ops should succeed: " + result);
        assertEquals("pure-cpu", result.getString("sandboxMode"));
        assertEquals("12", result.getString("printBuffer"));
        JsonValue skipped = result.get("skippedOps");
        assertNotNull(skipped, "ubind/ucontrol must be reported in skippedOps");
        assertTrue(skipped.size >= 2, "Expected at least 2 skipped ops, got " + skipped);
    }

    @Test
    void jsonSupportRejectsDeepNestingWithoutStackOverflow(){
        StringBuilder deep = new StringBuilder();
        for(int i = 0; i < 100; i++) deep.append('[');
        for(int i = 0; i < 100; i++) deep.append(']');
        assertThrows(IllegalArgumentException.class, () -> JsonSupport.parse(deep.toString()));

        // Brackets inside string literals must NOT trigger depth limit
        StringBuilder insideString = new StringBuilder("{\"code\":\"");
        for(int i = 0; i < 100; i++) insideString.append('[');
        insideString.append("\"}");
        JsonValue parsed = JsonSupport.parse(insideString.toString());
        assertEquals(100, JsonSupport.string(parsed, "code").length());
    }

    @Test
    void textUtilLimitHonorsSmallMaxAndSurrogatePairs(){
        assertEquals("abc", TextUtil.limit("abcdef", 3));
        assertTrue(TextUtil.limit("01234567890123456789", 10).length() <= 10);
        String withEmoji = "hello \uD83D\uDE00 world";
        String cut = TextUtil.limit(withEmoji, 7);
        assertFalse(Character.isHighSurrogate(cut.charAt(cut.length() - 1)), "Must not end on unpaired high surrogate");
    }

    @Test
    void modelLimitsUsesAnchoredMatching(){
        assertEquals(32_768, ModelLimits.inferKnownMaxOutput("glm-4.6"));
        assertEquals(0, ModelLimits.inferKnownMaxOutput("custom-foo1-model"));
        assertEquals(100_000, ModelLimits.inferKnownMaxOutput("openai/o3-mini"));
        assertEquals(128_000, ModelLimits.inferKnownMaxOutput("claude-sonnet-4.6"));
    }

    @Test
    void openAiJsonDoesNotInjectJsonObjectWhenToolsDisabled(){
        LlmRequest req = LlmRequest.builder()
            .endpoint("https://api.example.com/v1/chat/completions")
            .model("test-model")
            .userPrompt("Generate mlog")
            .temperature(0.5)
            .build();
        String json = OpenAIJson.chatRequest(req, ProviderCapabilities.textOnly(), false);
        assertFalse(json.contains("json_object"), "Must not inject response_format json_object");
        assertFalse(json.contains("response_format"), "Must not inject response_format");
        String withTemp = OpenAIJson.chatRequest(req, new ProviderCapabilities(true, false, false, true, false, false), false);
        assertTrue(withTemp.contains("\"temperature\":0.5"));
    }

    @Test
    void mlogLexerTreatsBareColonAsLabelNotInstruction(){
        MlogLexer.Source src = MlogLexer.scan(":\nset a 1\n");
        assertEquals(1, src.instructionCount);
        assertEquals(1, src.labelCount);
        assertTrue(src.lines.get(0).isLabel());
    }

    @Test
    void dsmlLinearScannerIgnoresCodeFencesAndAvoidsReDoS() throws Exception{
        Method fallback = AgentRunner.class.getDeclaredMethod("fallbackCalls", String.class, GameToolRegistry.class, int.class);
        fallback.setAccessible(true);
        GameToolRegistry tools = new GameToolRegistry();
        tools.register(new mlogcopilot.game.GameTool(){
            public String name(){ return "set_draft"; }
            public String description(){ return "test"; }
            public arc.util.serialization.JsonValue schema(){ return new arc.util.serialization.JsonValue(arc.util.serialization.JsonValue.ValueType.object); }
            public mlogcopilot.game.ToolResult execute(mlogcopilot.game.GameSnapshot s, arc.util.serialization.JsonValue a){
                return mlogcopilot.game.ToolResult.ok(new arc.util.serialization.JsonValue(arc.util.serialization.JsonValue.ValueType.object));
            }
        });

        String fenced = "```mlog\n# <｜DSML｜calls><｜DSML｜invoke name=\"set_draft\"><｜DSML｜parameter name=\"code\">bad</｜DSML｜parameter></｜DSML｜invoke></｜DSML｜calls>\nset a 1\n```";
        @SuppressWarnings("unchecked")
        List<LlmEvent> calls = (List<LlmEvent>)fallback.invoke(null, fenced, tools, 0);
        assertTrue(calls.isEmpty(), "DSML inside code fence must never be promoted into tool calls");

        // ReDoS stress: 100KB of unclosed nested DSML tags must complete in < 200ms
        StringBuilder malicious = new StringBuilder();
        for(int i = 0; i < 3000; i++){
            malicious.append("<｜DSML｜invoke name=\"set_draft\"><｜DSML｜parameter name=\"code\">x");
        }
        long start = System.nanoTime();
        fallback.invoke(null, malicious.toString(), tools, 0);
        long elapsedMs = (System.nanoTime() - start) / 1_000_000L;
        assertTrue(elapsedMs < 200L, "Linear DSML scan took too long: " + elapsedMs + "ms");
    }

    @Test
    void diffUtilCapsHugeInputsGracefully(){
        StringBuilder bigA = new StringBuilder();
        StringBuilder bigB = new StringBuilder();
        for(int i = 0; i < 5000; i++){
            bigA.append("set a ").append(i).append('\n');
            bigB.append("set b ").append(i).append('\n');
        }
        String diff = DiffUtil.unified(bigA.toString(), bigB.toString());
        assertTrue(diff.contains("... (diff truncated)"), "Expected truncation marker for >4000 line diff");
    }

    @Test
    void draftStoreCorruptMetaFallbackAndReservedNameAndLazyMeta() throws Exception{
        Path tmp = Files.createTempDirectory("mlog-debate-test");
        File dir = tmp.toFile();

        // Save reserved Windows name -> prefixed safely
        Method saveDraftToDir = DraftStore.class.getDeclaredMethod("saveDraftToDir", File.class, String.class, String.class);
        saveDraftToDir.setAccessible(true);
        String savedName = (String)saveDraftToDir.invoke(null, dir, "CON", "set x 1\nend");
        assertTrue(savedName.startsWith("draft-CON"), "Windows reserved name must be prefixed: " + savedName);

        // Lazy metadata listing does not populate code, readSavedCode loads it
        Method listMeta = DraftStore.class.getDeclaredMethod("listSavedInDir", File.class, boolean.class);
        listMeta.setAccessible(true);
        @SuppressWarnings("unchecked")
        List<DraftStore.SavedDraft> meta = (List<DraftStore.SavedDraft>)listMeta.invoke(null, dir, false);
        assertEquals(1, meta.size());
        assertEquals("", meta.get(0).code);
        assertEquals(2, meta.get(0).lineCount);

        Method readCode = DraftStore.class.getDeclaredMethod("readSavedCodeInDir", File.class, String.class);
        readCode.setAccessible(true);
        assertEquals("set x 1\nend", readCode.invoke(null, dir, savedName));

        // Corrupt/mismatched latest.meta still recovers valid latest.mlog
        File recDir = new File(dir, "rec");
        recDir.mkdirs();
        Files.write(new File(recDir, "latest.mlog").toPath(), "set ok 42\nend".getBytes(StandardCharsets.UTF_8));
        Files.write(new File(recDir, "latest.meta").toPath(), "codeHash=deadbeef\ntarget=StaleTarget\nprompt=sk-secret1234567890123456\n".getBytes(StandardCharsets.UTF_8));
        Method loadRec = DraftStore.class.getDeclaredMethod("loadRecoveryFromDir", File.class);
        loadRec.setAccessible(true);
        DraftStore.RecoverySnapshot snap = (DraftStore.RecoverySnapshot)loadRec.invoke(null, recDir);
        assertNotNull(snap);
        assertEquals("set ok 42\nend", snap.code);
        assertEquals("", snap.target, "Mismatched meta hash must drop stale target");
        assertEquals("", snap.prompt, "Mismatched meta hash must drop stale prompt");
    }
}
