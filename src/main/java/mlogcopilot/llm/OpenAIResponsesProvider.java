package mlogcopilot.llm;

import arc.util.serialization.JsonValue;

public final class OpenAIResponsesProvider implements LlmProvider{
    @Override
    public ProviderCapabilities capabilities(){
        return ProviderCapabilities.responses();
    }

    @Override
    public void stream(LlmRequest request, LlmEventListener listener) throws Exception{
        final StringBuilder toolArguments = new StringBuilder();
        final String[] toolId = {""};
        final String[] toolName = {""};
        String body = OpenAIJson.responsesRequest(request, capabilities());
        SseHttpClient.post(request, body, (event, data) -> {
            if(data == null || data.length() == 0 || "[DONE]".equals(data)) return;
            try{
                JsonValue json = JsonSupport.parse(data);
                if(event.contains("reasoning_summary_text.delta")){
                    listener.onEvent(LlmEvent.reasoning(JsonSupport.string(json, "delta")));
                }else if(event.contains("output_text.delta")){
                    listener.onEvent(LlmEvent.text(JsonSupport.string(json, "delta")));
                }else if(event.contains("function_call_arguments.delta")){
                    String delta = JsonSupport.string(json, "delta");
                    toolArguments.append(delta);
                }else if(event.contains("output_item.added")){
                    JsonValue item = JsonSupport.child(json, "item");
                    if(item != null && "function_call".equals(JsonSupport.string(item, "type"))){
                        toolId[0] = JsonSupport.string(item, "call_id", JsonSupport.string(item, "id"));
                        toolName[0] = JsonSupport.string(item, "name");
                        toolArguments.setLength(0);
                    }
                }else if(event.contains("function_call_arguments.done")){
                    String arguments = JsonSupport.string(json, "arguments", toolArguments.toString());
                    listener.onEvent(LlmEvent.toolCall(toolId[0], toolName[0], arguments));
                    toolArguments.setLength(0);
                }else if(event.contains("response.completed") || event.equals("response.done")){
                    listener.onEvent(LlmEvent.done());
                }else if(event.contains("error")){
                    listener.onEvent(LlmEvent.error(JsonSupport.string(json, "message", data)));
                }
            }catch(Throwable error){
                listener.onEvent(LlmEvent.error("Invalid provider event: " + error.getMessage()));
            }
        });
    }
}
