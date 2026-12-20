package mlogcopilot.llm;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class ModelLimitsTest{
    @Test
    void derivesModelsUrlFromChatAndResponsesEndpoints(){
        assertEquals("https://api.openai.com/v1/models",
            ModelLimits.deriveModelsUrl("https://api.openai.com/v1/chat/completions"));
        assertEquals("https://api.deepseek.com/v1/models",
            ModelLimits.deriveModelsUrl("https://api.deepseek.com/v1/responses"));
        assertEquals("https://openrouter.ai/api/v1/models",
            ModelLimits.deriveModelsUrl("https://openrouter.ai/api/v1/chat/completions"));
        assertNull(ModelLimits.deriveModelsUrl("ftp://invalid.example/v1/chat/completions"));
    }

    @Test
    void parsesOpenAiAndOpenRouterModelLimits(){
        String payload = "{\"data\":["
            + "{\"id\":\"deepseek/deepseek-r1\",\"context_length\":163840,\"top_provider\":{\"max_completion_tokens\":65536}},"
            + "{\"id\":\"gpt-5\",\"max_output_tokens\":65536,\"context_window\":400000}"
            + "]}";
        ModelLimits.ProbeResult ds = ModelLimits.parseModelsPayload(payload, "deepseek-r1");
        assertNotNull(ds);
        assertEquals(65536, ds.maxOutputTokens);
        assertEquals(163840, ds.contextLength);
        assertEquals("api", ds.source);

        ModelLimits.ProbeResult gpt5 = ModelLimits.parseModelsPayload(payload, "gpt-5");
        assertNotNull(gpt5);
        assertEquals(65536, gpt5.maxOutputTokens);
        assertEquals(400000, gpt5.contextLength);
    }

    @Test
    void infersKnownModelOutputAndContextWindowsAndOmitsMaxTokensInAutoMode(){
        assertEquals(65536, ModelLimits.inferKnownMaxOutput("deepseek-reasoner"));
        assertEquals(65536, ModelLimits.inferKnownMaxOutput("gemini-2.5-pro"));
        assertEquals(128_000, ModelLimits.inferKnownMaxOutput("claude-opus-4-6"));
        assertEquals(128_000, ModelLimits.inferKnownMaxOutput("gpt-5.4"));
        assertEquals(100_000, ModelLimits.inferKnownMaxOutput("o3-mini"));

        assertEquals(1_000_000, ModelLimits.resolveContextWindow(0, "gemini-4-carbon"));
        assertEquals(1_000_000, ModelLimits.resolveContextWindow(0, "claude-opus-4-6"));
        assertEquals(1_000_000, ModelLimits.resolveContextWindow(0, "claude-sonnet-4.6"));
        assertEquals(1_000_000, ModelLimits.resolveContextWindow(0, "gpt-5.6"));
        assertEquals(1_000_000, ModelLimits.resolveContextWindow(0, "deepseek-v4-flash"));
        assertEquals(1_000_000, ModelLimits.resolveContextWindow(0, "kimi-k3.1-pro"));
        assertEquals(1_000_000, ModelLimits.resolveContextWindow(0, "qwen3.8-max"));
        assertEquals(1_000_000, ModelLimits.resolveContextWindow(0, "grok-4.3"));
        assertEquals(400_000, ModelLimits.resolveContextWindow(0, "gpt-5.2"));
        assertEquals(262_144, ModelLimits.resolveContextWindow(0, "kimi-k2.5"));
        assertEquals(200_000, ModelLimits.resolveContextWindow(0, "glm-5.3"));
        assertEquals(128_000, ModelLimits.resolveContextWindow(0, "deepseek-reasoner"));
        assertEquals(128_000, ModelLimits.resolveContextWindow(0, "some-unknown-model"));
        assertEquals(262_144, ModelLimits.resolveContextWindow(262_144, "some-unknown-model"));

        LlmRequest autoReq = LlmRequest.builder()
            .model("deepseek-reasoner")
            .userPrompt("hello")
            .compactedSummary("Kept vault1 link and unitfor rules.")
            .maxOutputTokens(0)
            .build();
        String chat = OpenAIJson.chatRequest(autoReq, ProviderCapabilities.compatible());
        String resp = OpenAIJson.responsesRequest(autoReq, ProviderCapabilities.responses());
        assertFalse(chat.contains("\"max_tokens\""));
        assertFalse(resp.contains("\"max_output_tokens\""));
        assertTrue(chat.contains("Kept vault1 link"));
        assertTrue(resp.contains("Kept vault1 link"));
    }
}
