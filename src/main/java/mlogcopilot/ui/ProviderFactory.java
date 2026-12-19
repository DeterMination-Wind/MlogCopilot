package mlogcopilot.ui;

import mlogcopilot.llm.LlmProvider;
import mlogcopilot.llm.OpenAICompatibleProvider;
import mlogcopilot.llm.OpenAIResponsesProvider;
import mlogcopilot.llm.ProviderCapabilities;

public final class ProviderFactory{
    private ProviderFactory(){
    }

    public static LlmProvider create(){
        return create(CopilotSettings.platform(), CopilotSettings.provider());
    }

    static LlmProvider create(String platform, String protocol){
        if("responses".equalsIgnoreCase(protocol)) return new OpenAIResponsesProvider();
        if("deepseek".equalsIgnoreCase(platform)) return new OpenAICompatibleProvider(ProviderCapabilities.deepseek());
        return new OpenAICompatibleProvider();
    }
}
