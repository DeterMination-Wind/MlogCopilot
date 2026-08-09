package mlogcopilot.llm;

import arc.util.serialization.JsonValue;

public final class OpenAICompatibleProvider implements LlmProvider{
    private final ProviderCapabilities capabilities;

    public OpenAICompatibleProvider(){
        this(ProviderCapabilities.compatible());
    }

    public OpenAICompatibleProvider(ProviderCapabilities capabilities){
        this.capabilities = capabilities == null ? ProviderCapabilities.compatible() : capabilities;
    }

    @Override
    public ProviderCapabilities capabilities(){
        return capabilities;
    }

    @Override
    public void stream(LlmRequest request, LlmEventListener listener) throws Exception{
        final StringBuilder arguments = new StringBuilder();
        final String[] id = {""};
        final String[] name = {""};
        String body = OpenAIJson.chatRequest(request, capabilities);
        SseHttpClient.post(request, body, (event, data) -> {
            if(data == null || data.length() == 0 || "[DONE]".equals(data)){
                listener.onEvent(LlmEvent.done());
                return;
            }
            try{
                JsonValue root = JsonSupport.parse(data);
                JsonValue choices = JsonSupport.child(root, "choices");
                JsonValue choice = choices == null || choices.size == 0 ? null : choices.get(0);
                JsonValue delta = choice == null ? null : JsonSupport.child(choice, "delta");
                if(delta != null){
                    String text = JsonSupport.string(delta, "content");
                    if(text.length() > 0) listener.onEvent(LlmEvent.text(text));
                    String reasoning = JsonSupport.string(delta, "reasoning_content");
                    if(reasoning.length() == 0) reasoning = JsonSupport.string(delta, "reasoning");
                    if(reasoning.length() > 0) listener.onEvent(LlmEvent.reasoning(reasoning));

                    JsonValue calls = JsonSupport.child(delta, "tool_calls");
                    if(calls != null){
                        for(JsonValue call : calls){
                            id[0] = JsonSupport.string(call, "id", id[0]);
                            JsonValue function = JsonSupport.child(call, "function");
                            if(function != null){
                                name[0] = JsonSupport.string(function, "name", name[0]);
                                arguments.append(JsonSupport.string(function, "arguments"));
                            }
                        }
                    }
                }
                String finish = JsonSupport.string(choice, "finish_reason");
                if(finish.length() > 0 && arguments.length() > 0){
                    listener.onEvent(LlmEvent.toolCall(id[0], name[0], arguments.toString()));
                    arguments.setLength(0);
                }
            }catch(Throwable error){
                listener.onEvent(LlmEvent.error("Invalid provider event: " + error.getMessage()));
            }
        });
    }
}
