package mlogcopilot.ui;

import mlogcopilot.llm.LlmProvider;
import mlogcopilot.llm.OpenAICompatibleProvider;
import mlogcopilot.llm.OpenAIResponsesProvider;
import mlogcopilot.llm.ProviderCapabilities;

public final class ProviderFactory{
    private ProviderFactory(){
    }

    public static LlmProvider create(){
        if("responses".equalsIgnoreCase(CopilotSettings.provider())) return new OpenAIResponsesProvider();
        if("deepseek".equalsIgnoreCase(CopilotSettings.platform())) return new OpenAICompatibleProvider(ProviderCapabilities.deepseek());
        return new OpenAICompatibleProvider();
    }
}
