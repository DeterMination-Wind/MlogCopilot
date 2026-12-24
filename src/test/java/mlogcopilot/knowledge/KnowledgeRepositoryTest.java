package mlogcopilot.knowledge;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

final class KnowledgeRepositoryTest{
    @Test
    void loadsBuiltinAndUpstreamMindcodePacks(){
        KnowledgeRepository repo = new KnowledgeRepository(null);
        KnowledgePack pitfalls = repo.pack(KnowledgeRepository.PACK_CORE_PITFALLS);
        KnowledgePack sugar = repo.pack(KnowledgeRepository.PACK_LOGICSUGAR_BLOCKS);
        KnowledgePack mindcodeTips = repo.pack(KnowledgeRepository.PACK_MINDCODE_TIPS);
        KnowledgePack mindcodeV8 = repo.pack(KnowledgeRepository.PACK_MINDCODE_V8);
        KnowledgePack mindcodeFuncs = repo.pack(KnowledgeRepository.PACK_MINDCODE_FUNCTIONS);

        assertNotNull(pitfalls);
        assertNotNull(sugar);
        assertNotNull(mindcodeTips);
        assertNotNull(mindcodeV8);
        assertNotNull(mindcodeFuncs);

        assertFalse(pitfalls.entries.isEmpty());
        assertFalse(sugar.entries.isEmpty());
        assertFalse(mindcodeTips.entries.isEmpty(), "Expected upstream Mindcode MINDUSTRY-TIPS-N-TRICKS.markdown bundled");
        assertFalse(mindcodeV8.entries.isEmpty(), "Expected upstream Mindcode MINDUSTRY-8.markdown bundled");
        assertFalse(mindcodeFuncs.entries.isEmpty(), "Expected upstream Mindcode FUNCTIONS-82.markdown bundled");
    }

    @Test
    void searchesAndReadsEnabledPacksAndBlocksDisabledPacks(){
        KnowledgeRepository repo = new KnowledgeRepository(null);
        Set<String> enabled = repo.defaultEnabledPackIds(true);
        assertTrue(enabled.contains(KnowledgeRepository.PACK_LOGICSUGAR_BLOCKS));
        assertTrue(enabled.contains(KnowledgeRepository.PACK_CORE_PITFALLS));
        assertTrue(enabled.contains(KnowledgeRepository.PACK_MINDCODE_TIPS));
        assertFalse(enabled.contains(KnowledgeRepository.PACK_MINDCODE_FUNCTIONS));

        Map<String, Object> search = repo.search(enabled, false, "unitfor unitpool", "", 0);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> results = (List<Map<String, Object>>)search.get("results");
        assertFalse(results.isEmpty());
        assertEquals(KnowledgeRepository.PACK_LOGICSUGAR_BLOCKS, results.get(0).get("pack"));
        assertEquals("unit-control-blocks", results.get(0).get("entry"));

        Map<String, Object> read = repo.readEntry(enabled, false, KnowledgeRepository.PACK_LOGICSUGAR_BLOCKS, "unit-control-blocks", 0);
        assertFalse(read.containsKey("error"));
        assertTrue(String.valueOf(read.get("content")).contains("unitpoolop"));

        KnowledgePack pitfalls = repo.pack(KnowledgeRepository.PACK_CORE_PITFALLS);
        KnowledgeEntry ownership = pitfalls.findEntry("unit-ownership-flags");
        assertNotNull(ownership);
        assertFalse(ownership.content.contains("100000"));
        assertTrue(ownership.content.contains("floor(@thisx) * 1000"));
        assertTrue(ownership.content.contains("@controlled"));
        assertTrue(ownership.content.contains("Custom flag layouts"));
        KnowledgeEntry blocks = repo.pack(KnowledgeRepository.PACK_LOGICSUGAR_BLOCKS).findEntry("unit-control-blocks");
        assertNotNull(blocks);
        assertFalse(blocks.content.contains("100000"));
        assertTrue(blocks.content.contains("floor(@thisx) * 1000"));

        Map<String, Object> blocked = repo.readEntry(enabled, false, KnowledgeRepository.PACK_MINDCODE_FUNCTIONS,
            repo.pack(KnowledgeRepository.PACK_MINDCODE_FUNCTIONS).entries.get(0).entryId, 0);
        assertTrue(blocked.containsKey("error"));
    }

    @Test
    void loadsPythonAndTypeScriptCustomKnowledgeFiles(@TempDir Path tempDir) throws Exception{
        Files.writeString(tempDir.resolve("unit-demo.py"),
            "def recover():\n  ubind(@flare)\n  break\n", StandardCharsets.UTF_8);
        Files.writeString(tempDir.resolve("unit-demo.ts"),
            "const squad = unitpool(6);\n", StandardCharsets.UTF_8);
        Files.writeString(tempDir.resolve("notes.md"), "# Notes\nUseful notes.\n", StandardCharsets.UTF_8);

        KnowledgeRepository repo = new KnowledgeRepository(tempDir.toFile());
        KnowledgePack custom = repo.pack(KnowledgeRepository.PACK_CUSTOM_LOCAL);
        assertNotNull(custom);
        assertEquals(3, custom.entries.size());
        assertNotNull(custom.findEntry("unit-demo"));
        assertNotNull(custom.findEntry("unit-demo-2"));
        assertNotNull(custom.findEntry("notes"));
        assertEquals("unit-demo.py", custom.findEntry("unit-demo").tags.get(1));
    }

    @Test
    void promptIndexRemainsCompactAndReflectsLogicSugarPreference(){
        KnowledgeRepository repo = new KnowledgeRepository(null);
        Set<String> enabled = repo.defaultEnabledPackIds(true);
        int estimated = repo.estimateTotalIndexTokens(enabled, false);
        assertTrue(estimated < 1500, "Expected compact index < 1500 tokens, got " + estimated);

        String index = repo.buildPromptIndex(enabled, false, true);
        assertTrue(index.contains("logicsugar-blocks"));
        assertTrue(index.contains("unit-control-blocks"));
        assertTrue(index.contains("core-pitfalls"));
        assertTrue(index.contains("mindcode-tips"));
    }

    @Test
    void loadsCustomLocalFilesAndPaginatesLongEntries(@TempDir Path tempDir) throws Exception{
        File customFile = tempDir.resolve("my-turret-trick.md").toFile();
        StringBuilder big = new StringBuilder("# Custom Turret Trick\n");
        for(int i = 0; i < 200; i++){
            big.append("Line ").append(i).append(": use ulocate and unitpool for turret ammo delivery.\n");
        }
        try(FileOutputStream fos = new FileOutputStream(customFile)){
            fos.write(big.toString().getBytes(StandardCharsets.UTF_8));
        }

        KnowledgeRepository repo = new KnowledgeRepository(tempDir.toFile());
        KnowledgePack custom = repo.pack(KnowledgeRepository.PACK_CUSTOM_LOCAL);
        assertNotNull(custom);
        assertEquals(1, custom.entries.size());

        Set<String> enabled = new LinkedHashSet<>(Collections.singletonList(KnowledgeRepository.PACK_CUSTOM_LOCAL));
        Map<String, Object> page1 = repo.readEntry(enabled, false, KnowledgeRepository.PACK_CUSTOM_LOCAL, "my-turret-trick", 0);
        assertEquals(Boolean.TRUE, page1.get("has_more"));
        int nextOffset = ((Number)page1.get("next_offset")).intValue();
        assertTrue(nextOffset > 0);

        Map<String, Object> page2 = repo.readEntry(enabled, false, KnowledgeRepository.PACK_CUSTOM_LOCAL, "my-turret-trick", nextOffset);
        assertFalse(page2.containsKey("error"));
        assertFalse(String.valueOf(page2.get("content")).isEmpty());
    }
}
