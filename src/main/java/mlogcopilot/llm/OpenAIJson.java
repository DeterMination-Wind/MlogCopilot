package mlogcopilot.llm;

public final class OpenAIJson{
    private OpenAIJson(){
    }

    public static String responsesRequest(LlmRequest request, ProviderCapabilities capabilities){
        StringBuilder json = new StringBuilder("{\"model\":");
        quote(json, request.model);
        field(json, "instructions", request.systemPrompt);
        if(request.history.isEmpty() && request.followUp.isEmpty()){
            field(json, "input", request.userPrompt);
        }else{
            json.append(",\"input\":[");
            message(json, "user", request.userPrompt);
            for(LlmTurn turn : request.history){
                if(!turn.text.isEmpty()){
                    json.append(',');
                    message(json, "assistant", turn.text);
                }
                for(LlmEvent call : turn.calls){
                    for(String item : call.responseContext) json.append(',').append(item);
                    json.append(",{\"type\":\"function_call\"");
                    field(json, "call_id", call.id);
                    field(json, "name", call.name);
                    field(json, "arguments", call.arguments);
                    json.append('}');
                }
                for(int i = 0; i < turn.calls.size(); i++){
                    json.append(",{\"type\":\"function_call_output\"");
                    field(json, "call_id", turn.calls.get(i).id);
                    field(json, "output", turn.outputs.get(i));
                    json.append('}');
                }
            }
            finishHistory(json, request);
        }
        return finishRequest(json, request, capabilities, true);
    }

    public static String chatRequest(LlmRequest request, ProviderCapabilities capabilities){
        StringBuilder json = new StringBuilder("{\"model\":");
        quote(json, request.model);
        json.append(",\"messages\":[");
        if(!request.systemPrompt.isEmpty()){
            message(json, "system", request.systemPrompt);
            json.append(',');
        }
        message(json, "user", request.userPrompt);
        for(LlmTurn turn : request.history){
            json.append(",{\"role\":\"assistant\"");
            field(json, "content", turn.text);
            String context = turn.calls.get(0).chatContext;
            if(!context.isEmpty()) field(json, "reasoning_content", context);
            json.append(",\"tool_calls\":[");
            for(int i = 0; i < turn.calls.size(); i++){
                LlmEvent call = turn.calls.get(i);
                if(i > 0) json.append(',');
                json.append("{\"type\":\"function\"");
                field(json, "id", call.id);
                json.append(",\"function\":{\"name\":");
                quote(json, call.name);
                field(json, "arguments", call.arguments);
                json.append("}}");
            }
            json.append("]}");
            for(int i = 0; i < turn.calls.size(); i++){
                json.append(",{\"role\":\"tool\"");
                field(json, "tool_call_id", turn.calls.get(i).id);
                field(json, "content", turn.outputs.get(i));
                json.append('}');
            }
        }
        finishHistory(json, request);
        return finishRequest(json, request, capabilities, false);
    }

    private static void message(StringBuilder out, String role, String text){
        out.append("{\"role\":");
        quote(out, role);
        field(out, "content", text);
        out.append('}');
    }

    private static void finishHistory(StringBuilder out, LlmRequest request){
        if(!request.followUp.isEmpty()){
            out.append(',');
            message(out, "user", request.followUp);
        }
        out.append(']');
    }

    private static String finishRequest(StringBuilder out, LlmRequest request, ProviderCapabilities capabilities, boolean responses){
        out.append(",\"stream\":").append(request.streaming);
        out.append(responses ? ",\"max_output_tokens\":" : ",\"max_tokens\":").append(request.maxOutputTokens);
        if(capabilities.reasoningControl && request.thinkingEnabled && !"auto".equalsIgnoreCase(request.reasoningEffort)){
            out.append(responses ? ",\"reasoning\":{\"effort\":" : ",\"reasoning_effort\":");
            quote(out, request.reasoningEffort);
            if(responses) out.append('}');
        }else if(capabilities.thinkingToggle){
            out.append(",\"thinking\":{\"type\":\"")
                .append(request.thinkingEnabled ? "enabled" : "disabled")
                .append("\"}");
        }
        if(capabilities.temperature && request.temperature != null && Double.isFinite(request.temperature)){
            out.append(",\"temperature\":").append(request.temperature);
        }
        if(capabilities.tools && !request.tools.isEmpty()){
            out.append(",\"tools\":[");
            for(int i = 0; i < request.tools.size(); i++){
                if(i > 0) out.append(',');
                LlmToolDefinition tool = request.tools.get(i);
                out.append("{\"type\":\"function\",");
                if(responses) out.append("\"strict\":false,");
                else out.append("\"function\":{");
                out.append("\"name\":");
                quote(out, tool.name);
                field(out, "description", tool.description);
                out.append(",\"parameters\":").append(tool.parametersJson);
                if(!responses) out.append('}');
                out.append('}');
            }
            out.append(']');
        }else if(!responses && !request.tools.isEmpty()){
            out.append(",\"response_format\":{\"type\":\"json_object\"}");
        }
        return out.append('}').toString();
    }

    private static void field(StringBuilder out, String name, String value){
        out.append(",\"").append(name).append("\":");
        quote(out, value);
    }

    public static void quote(StringBuilder out, String value){
        out.append('"');
        if(value != null){
            for(int i = 0; i < value.length(); i++){
                char c = value.charAt(i);
                switch(c){
                    case '"': out.append("\\\""); break;
                    case '\\': out.append("\\\\"); break;
                    case '\n': out.append("\\n"); break;
                    case '\r': out.append("\\r"); break;
                    case '\t': out.append("\\t"); break;
                    case '\b': out.append("\\b"); break;
                    case '\f': out.append("\\f"); break;
                    default:
                        if(c < 0x20){
                            String hex = Integer.toHexString(c);
                            out.append("\\u0000", 0, 6 - hex.length()).append(hex);
                        }else{
                            out.append(c);
                        }
                }
            }
        }
        out.append('"');
    }
}
