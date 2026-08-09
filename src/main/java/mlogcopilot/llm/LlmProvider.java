package mlogcopilot.llm;

public interface LlmProvider{
    ProviderCapabilities capabilities();
    void stream(LlmRequest request, LlmEventListener listener) throws Exception;
}
