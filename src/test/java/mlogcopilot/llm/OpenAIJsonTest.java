package mlogcopilot.llm;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class OpenAIJsonTest{
    @Test
    void mapsResponsesAndChatTokenParameters(){
        LlmRequest request = LlmRequest.builder().model("model").systemPrompt("system").userPrompt("say \"hi\"").maxOutputTokens(123).build();
        String responses = OpenAIJson.responsesRequest(request, ProviderCapabilities.responses());
        String chat = OpenAIJson.chatRequest(request, ProviderCapabilities.compatible());
        assertTrue(responses.contains("max_output_tokens"));
        assertTrue(!responses.contains("max_tokens"));
        assertTrue(chat.contains("max_tokens"));
        assertTrue(!chat.contains("max_output_tokens"));
        assertTrue(chat.contains("say \\\"hi\\\""));
    }

    @Test
    void omitsUnsupportedToolsAndTemperature(){
        LlmRequest request = LlmRequest.builder().model("model").userPrompt("x").temperature(0.2).addTool(new LlmToolDefinition("inspect", "read", "{}" )).build();
        String body = OpenAIJson.chatRequest(request, ProviderCapabilities.textOnly());
        assertTrue(!body.contains("\"tools\""));
        assertTrue(!body.contains("temperature"));
        assertTrue(!body.contains("response_format"));
    }

    @Test
    void mapsThinkingControlsOnlyForProvidersThatDeclareThem(){
        LlmRequest enabled = LlmRequest.builder()
            .model("model")
            .userPrompt("x")
            .thinkingEnabled(true)
            .reasoningEffort("high")
            .build();
        String responses = OpenAIJson.responsesRequest(enabled, ProviderCapabilities.responses());
        String deepseek = OpenAIJson.chatRequest(enabled, ProviderCapabilities.deepseek());
        String compatible = OpenAIJson.chatRequest(enabled, ProviderCapabilities.compatible());

        assertTrue(responses.contains("\"reasoning\":{\"effort\":\"high\"}"));
        assertTrue(deepseek.contains("\"thinking\":{\"type\":\"enabled\"}"));
        assertFalse(compatible.contains("\"thinking\""));
        assertFalse(compatible.contains("\"reasoning\""));

        LlmRequest disabled = enabled.toBuilder().thinkingEnabled(false).build();
        assertFalse(OpenAIJson.responsesRequest(disabled, ProviderCapabilities.responses()).contains("\"reasoning\""));
        assertTrue(OpenAIJson.chatRequest(disabled, ProviderCapabilities.deepseek()).contains("\"thinking\":{\"type\":\"disabled\"}"));
    }
}
