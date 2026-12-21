package mlogcopilot.llm;

public final class OpenAIJson{
    private OpenAIJson(){
    }

    public static String responsesRequest(LlmRequest request, ProviderCapabilities capabilities){
        StringBuilder json = new StringBuilder("{\"model\":");
        quote(json, request.model);
        field(json, "instructions", request.systemPrompt);
        if(request.history.isEmpty() && request.followUp.isEmpty() && request.compactedSummary.isEmpty()){
            field(json, "input", request.userPrompt);
        }else{
            json.append(",\"input\":[");
            // Merge adjacent user messages (userPrompt + compactedSummary + followUp when history is empty)
            // so strict role-alternation providers never reject consecutive user turns.
            message(json, "user", mergeLeadingUserText(request));
            for(LlmTurn turn : request.history){
                if(!turn.text.isEmpty()){
                    json.append(',');
                    message(json, "assistant", turn.text);
                }
                if(!turn.calls.isEmpty()){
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
                }else if(!turn.outputs.isEmpty() && !turn.outputs.get(0).isEmpty()){
                    json.append(',');
                    message(json, "user", turn.outputs.get(0));
                }
            }
            finishHistory(json, request);
        }
        return finishRequest(json, request, capabilities, true, false);
    }

    public static String chatRequest(LlmRequest request, ProviderCapabilities capabilities){
        return chatRequest(request, capabilities, false);
    }

    public static String chatRequest(LlmRequest request, ProviderCapabilities capabilities, boolean includeUsage){
        StringBuilder json = new StringBuilder("{\"model\":");
        quote(json, request.model);
        json.append(",\"messages\":[");
        if(!request.systemPrompt.isEmpty()){
            message(json, "system", request.systemPrompt);
            json.append(',');
        }
        // Keep user turns strictly alternating with assistant/tool turns.
        message(json, "user", mergeLeadingUserText(request));
        for(LlmTurn turn : request.history){
            json.append(",{\"role\":\"assistant\"");
            field(json, "content", turn.text);
            if(!turn.calls.isEmpty()){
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
            }else{
                json.append('}');
                if(!turn.outputs.isEmpty() && !turn.outputs.get(0).isEmpty()){
                    json.append(',');
                    message(json, "user", turn.outputs.get(0));
                }
            }
        }
        finishHistory(json, request);
        return finishRequest(json, request, capabilities, false, includeUsage);
    }

    private static String mergeLeadingUserText(LlmRequest request){
        StringBuilder sb = new StringBuilder(request.userPrompt == null ? "" : request.userPrompt);
        if(request.compactedSummary != null && !request.compactedSummary.isEmpty()){
            if(sb.length() > 0) sb.append("\n\n");
            sb.append("[Compacted earlier tool context]\n").append(request.compactedSummary);
        }
        if(request.history.isEmpty() && request.followUp != null && !request.followUp.isEmpty()){
            if(sb.length() > 0) sb.append("\n\n");
            sb.append(request.followUp);
        }
        return sb.toString();
    }

    private static void message(StringBuilder out, String role, String text){
        out.append("{\"role\":");
        quote(out, role);
        field(out, "content", text);
        out.append('}');
    }

    private static void finishHistory(StringBuilder out, LlmRequest request){
        if(!request.history.isEmpty() && !request.followUp.isEmpty()){
            out.append(',');
            message(out, "user", request.followUp);
        }
        out.append(']');
    }

    private static String finishRequest(StringBuilder out, LlmRequest request, ProviderCapabilities capabilities, boolean responses, boolean includeUsage){
        out.append(",\"stream\":").append(request.streaming);
        if(!responses && request.streaming && includeUsage){
            out.append(",\"stream_options\":{\"include_usage\":true}");
        }
        if(request.maxOutputTokens > 0){
            out.append(responses ? ",\"max_output_tokens\":" : ",\"max_tokens\":").append(request.maxOutputTokens);
        }
        if(capabilities.reasoningControl && request.thinkingEnabled && !"auto".equalsIgnoreCase(request.reasoningEffort)){
            out.append(responses ? ",\"reasoning\":{\"effort\":" : ",\"reasoning_effort\":");
            quote(out, request.reasoningEffort);
            if(responses) out.append('}');
        }else if(!responses && capabilities.thinkingToggle){
            out.append(",\"thinking\":{\"type\":\"")
                .append(request.thinkingEnabled ? "enabled" : "disabled")
                .append("\"}");
        }
        if(capabilities.temperature && request.temperature != null
            && !Double.isNaN(request.temperature.doubleValue()) && !Double.isInfinite(request.temperature.doubleValue())){
            out.append(",\"temperature\":").append(request.temperature);
        }
        if(capabilities.tools && !request.tools.isEmpty()){
            out.append(",\"tools\":[");
            for(int i = 0; i < request.tools.size(); i++){
                LlmToolDefinition tool = request.tools.get(i);
                if(i > 0) out.append(',');
                if(responses){
                    out.append("{\"type\":\"function\"");
                    field(out, "name", tool.name);
                    field(out, "description", tool.description);
                    out.append(",\"parameters\":").append(tool.parametersJson).append('}');
                }else{
                    out.append("{\"type\":\"function\",\"function\":{\"name\":");
                    quote(out, tool.name);
                    field(out, "description", tool.description);
                    out.append(",\"parameters\":").append(tool.parametersJson).append("}}");
                }
            }
            out.append(']');
        }
        return out.append('}').toString();
    }

    private static void field(StringBuilder out, String name, String value){
        out.append(',');
        quote(out, name);
        out.append(':');
        quote(out, value);
    }

    public static void quote(StringBuilder out, String value){
        out.append('"');
        String text = value == null ? "" : value;
        for(int i = 0; i < text.length(); i++){
            char c = text.charAt(i);
            if(c == '"') out.append("\\\"");
            else if(c == '\\') out.append("\\\\");
            else if(c == '\n') out.append("\\n");
            else if(c == '\r') out.append("\\r");
            else if(c == '\t') out.append("\\t");
            else if(c < 0x20) out.append(String.format("\\u%04x", (int)c));
            else out.append(c);
        }
        out.append('"');
    }
}
