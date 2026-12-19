package mlogcopilot.ui;

import arc.Core;
import arc.Settings;
import mlogcopilot.llm.LlmEvent;
import mlogcopilot.llm.LlmEventListener;
import mlogcopilot.llm.LlmProvider;
import mlogcopilot.llm.LlmRequest;
import mlogcopilot.llm.OpenAIResponsesProvider;
import mlogcopilot.llm.ProviderCapabilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.SocketTimeoutException;

import static org.junit.jupiter.api.Assertions.*;

class CopilotSettingsTest{
    private Settings previous;

    @BeforeEach void isolate(){
        previous = Core.settings;
        Core.settings = new Settings();
    }

    @AfterEach void restore(){
        CopilotSettings.setRememberKey(false, "");
        Core.settings = previous;
    }

    @Test void bearerKeyIsScopedToSessionAndOrigin(){
        CopilotSettings.save("custom", "https://test.invalid/v1/chat/completions", "model", "temporary", false, 3, 1);
        assertEquals("temporary", CopilotSettings.apiKey());
        assertEquals("", Core.settings.getString(CopilotSettings.KEY_API_KEY, ""));
        CopilotSettings.setRememberKey(true, "stored");
        CopilotSettings.setEndpoint("https://TEST.invalid:443/v1/responses");
        assertEquals("stored", CopilotSettings.apiKey());
        CopilotSettings.setEndpoint("http://test.invalid/v1/responses");
        assertEquals("", CopilotSettings.apiKey());
        assertFalse(CopilotSettings.rememberKey());
        CopilotSettings.setRememberKey(true, "stored");
        CopilotSettings.selectPlatform("ollama");
        assertEquals("", Core.settings.getString(CopilotSettings.KEY_API_KEY, ""));
        assertEquals("", CopilotSettings.apiKey());
        assertFalse(CopilotSettings.sameOrigin("https://test.invalid", "https://test.invalid:81"));
    }

    @Test void customProtocolAndRunOptionsRoundTrip(){
        assertTrue(CopilotSettings.showHud());
        assertTrue(CopilotSettings.streaming());
        assertEquals(120000L, CopilotSettings.limits().requestTimeoutMillis);
        CopilotSettings.save("custom", "https://test.invalid/v1/responses", "x", "", false, 6, 0);
        CopilotSettings.saveOptions(false, false, 45, "responses");
        assertFalse(CopilotSettings.showHud());
        assertFalse(CopilotSettings.streaming());
        assertEquals(45000L, CopilotSettings.limits().requestTimeoutMillis);
        assertEquals(6, CopilotSettings.limits().maxToolRounds);
        assertEquals(0, CopilotSettings.limits().maxRepairAttempts);
        assertTrue(ProviderFactory.create() instanceof OpenAIResponsesProvider);
        assertEquals("", CopilotSettings.configurationError());
        CopilotSettings.saveOptions(true, true, 99999, "compatible");
        assertEquals(600, CopilotSettings.timeoutSeconds());
        assertFalse(CopilotSettings.configurationError().isEmpty());
    }

    @Test void protocolSwitchPreservesPathPrefixAndQueryParameters(){
        String chat = "https://test.invalid/api/v1/chat/completions?return=/responses";
        String responses = "https://test.invalid/api/v1/responses?return=/responses";
        assertEquals("compatible", CopilotSettings.inferProtocol(chat, "responses"));
        assertEquals(responses, CopilotSettings.switchProtocol(chat, "responses"));
        assertEquals(chat, CopilotSettings.switchProtocol(responses, "compatible"));
        String proxy = "https://test.invalid/proxy?target=/chat/completions";
        assertEquals(proxy, CopilotSettings.switchProtocol(proxy, "responses"));
    }

    @Test void malformedInputsCannotBeTestedOrSaved(){
        for(String value : new String[]{"file:///tmp/a", "ftp://host", "https://", "http://x#foo",
                "https://key@host", "https://x:99999", "not a URL"}){
            assertFalse(CopilotSettings.configurationError(value, "x", "compatible", "").isEmpty());
        }
        String local = "http://[::1]:11434/v1/chat/completions";
        assertTrue(CopilotSettings.configurationError(local, "x", "compatible", "").isEmpty());
        assertFalse(CopilotSettings.configurationError(local, " ", "compatible", "").isEmpty());
        assertFalse(CopilotSettings.configurationError(local, "x", "compatible", "key\ninjected").isEmpty());
        assertFalse(CopilotSettings.configurationError(local, "x", "responses", "").isEmpty());
    }

    @Test void connectionProbeRequiresTextAndNeverEchoesErrorDetails(){
        assertEquals("", probe(listener -> listener.onEvent(LlmEvent.text("OK"))));
        assertEquals("test-empty", probe(listener -> listener.onEvent(LlmEvent.done())));
        assertEquals("test-timeout", probe(listener -> { throw new SocketTimeoutException("private"); }));
        assertEquals("test-auth", probe(listener -> { throw new Exception("HTTP 401 private"); }));
        assertEquals("test-limit", probe(listener -> listener.onEvent(LlmEvent.error("HTTP 429 private"))));
        assertEquals("test-failed", probe(listener -> listener.onEvent(LlmEvent.error("private"))));
    }

    private static String probe(FakeResponse response){
        return ProviderProbe.run(new LlmProvider(){
            public ProviderCapabilities capabilities(){ return ProviderCapabilities.compatible(); }
            public void stream(LlmRequest request, LlmEventListener listener) throws Exception{ response.run(listener); }
        }, LlmRequest.builder().build());
    }

    private interface FakeResponse{
        void run(LlmEventListener listener) throws Exception;
    }
}
