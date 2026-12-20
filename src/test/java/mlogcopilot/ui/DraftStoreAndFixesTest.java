package mlogcopilot.ui;

import mlogcopilot.agent.AgentSession;
import mlogcopilot.llm.LlmEvent;
import mlogcopilot.llm.LlmTurn;
import mlogcopilot.mlog.MlogValidationResult;
import mlogcopilot.mlog.MlogValidator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

final class DraftStoreAndFixesTest{

    @Test
    void draftStoreSavesListsAndDeletesAtomically(@TempDir Path tempDir){
        File dir = tempDir.resolve("saved").toFile();
        assertTrue(dir.mkdirs());
        String savedName = DraftStore.saveDraftToDir(dir, "运输机控制.mlog", "set a 1\r\nend\r\n");
        assertFalse(savedName.startsWith("ERR:"), savedName);
        assertTrue(savedName.endsWith(".mlog"));

        List<DraftStore.SavedDraft> list = DraftStore.listSavedInDir(dir);
        assertEquals(1, list.size());
        assertEquals(savedName, list.get(0).fileName);
        assertEquals("set a 1\nend\n", list.get(0).code);

        assertTrue(DraftStore.deleteSavedInDir(dir, savedName));
        assertTrue(DraftStore.listSavedInDir(dir).isEmpty());
    }

    @Test
    void recoverySnapshotRoundTrips(@TempDir Path tempDir){
        File dir = tempDir.resolve("recovery").toFile();
        assertTrue(dir.mkdirs());
        DraftStore.saveRecoveryToDir(dir, "Logic Processor 12, 34", "build flare logic", "set x 1\nend");

        DraftStore.RecoverySnapshot snap = DraftStore.loadRecoveryFromDir(dir);
        assertNotNull(snap);
        assertEquals("Logic Processor 12, 34", snap.target);
        assertEquals("build flare logic", snap.prompt);
        assertEquals("set x 1\nend", snap.code);
    }

    @Test
    void clipboardCleanerStripsBlankLines(){
        String cleaned = Workbench.cleanCodeForClipboard("set a 1\r\n\r\n   \nloop:\nop add a a 1\n\nend\n");
        assertEquals("set a 1\nloop:\nop add a a 1\nend", cleaned);
    }

    @Test
    void mainThreadRegistrationPreventsSelfDeadlock(){
        MlogValidator.registerMainThread();
        assertTrue(MlogValidator.isMainThread());
        MlogValidationResult result = new MlogValidator().validateInGame("set a 1\nend", false, null);
        assertFalse(result.hasErrors());
        assertEquals("set a 1\nend", result.compiledCode);
    }

    @Test
    void staleGenerationCannotCommitOverNewRun(){
        AgentSession session = new AgentSession();
        int gen1 = session.beginRun();
        int gen2 = session.beginRun();
        List<LlmTurn> stale = Collections.singletonList(new LlmTurn("stale", Collections.<LlmEvent>emptyList(), Collections.<String>emptyList()));
        assertFalse(session.commitIfCurrent(gen1, "p1", "", stale));
        assertEquals(0, session.turnCount());

        List<LlmTurn> fresh = Collections.singletonList(new LlmTurn("fresh", Collections.<LlmEvent>emptyList(), Collections.<String>emptyList()));
        assertTrue(session.commitIfCurrent(gen2, "p2", "", fresh));
        assertEquals(1, session.turnCount());
        assertEquals("p2", session.initialUserPrompt());
    }
}
