package mlogcopilot.llm;

import java.util.List;

public final class OpenAIJson{
    private OpenAIJson(){
    }

    public static String responsesRequest(LlmRequest request, ProviderCapabilities capabilities){
        StringBuilder json = new StringBuilder();
        json.append('{');
        field(json, "model", request.model, true);
        field(json, "instructions", request.systemPrompt, false);
        field(json, "input", request.userPrompt, false);
        json.append(",\"stream\":true");
        json.append(",\"max_output_tokens\":").append(Math.max(1, request.maxOutputTokens));
        appendReasoning(json, request, capabilities);
        if(capabilities.temperature && request.temperature != null){
            json.append(",\"temperature\":").append(request.temperature);
        }
        if(capabilities.tools && !request.tools.isEmpty()){
            json.append(",\"tools\":[");
            appendResponseTools(json, request.tools);
            json.append(']');
        }
        json.append('}');
        return json.toString();
    }

    public static String chatRequest(LlmRequest request, ProviderCapabilities capabilities){
        StringBuilder json = new StringBuilder();
        json.append('{');
        field(json, "model", request.model, true);
        json.append(",\"messages\":[");
        boolean hasMessage = false;
        if(request.systemPrompt.length() > 0){
            json.append("{\"role\":\"system\",\"content\":");
            quote(json, request.systemPrompt);
            json.append('}');
            hasMessage = true;
        }
        if(hasMessage) json.append(',');
        json.append("{\"role\":\"user\",\"content\":");
        quote(json, request.userPrompt);
        json.append("}]");
        json.append(",\"stream\":true");
        json.append(",\"max_tokens\":").append(Math.max(1, request.maxOutputTokens));
        appendReasoning(json, request, capabilities);
        if(capabilities.temperature && request.temperature != null){
            json.append(",\"temperature\":").append(request.temperature);
        }
        if(capabilities.tools && !request.tools.isEmpty()){
            json.append(",\"tools\":[");
            appendChatTools(json, request.tools);
            json.append(']');
        }else if(!request.tools.isEmpty()){
            json.append(",\"response_format\":{\"type\":\"json_object\"}");
        }
        json.append('}');
        return json.toString();
    }

    private static void appendReasoning(StringBuilder out, LlmRequest request, ProviderCapabilities capabilities){
        if(capabilities.reasoningControl && request.thinkingEnabled && request.reasoningEffort != null && !"auto".equalsIgnoreCase(request.reasoningEffort)){
            out.append(",\"reasoning\":{\"effort\":");
            quote(out, request.reasoningEffort);
            out.append('}');
        }else if(capabilities.thinkingToggle){
            out.append(",\"thinking\":{\"type\":\"")
                .append(request.thinkingEnabled ? "enabled" : "disabled")
                .append("\"}");
        }
    }

    private static void appendResponseTools(StringBuilder out, List<LlmToolDefinition> tools){
        for(int i = 0; i < tools.size(); i++){
            if(i > 0) out.append(',');
            LlmToolDefinition tool = tools.get(i);
            out.append("{\"type\":\"function\",\"name\":");
            quote(out, tool.name);
            out.append(",\"description\":");
            quote(out, tool.description);
            out.append(",\"parameters\":").append(tool.parametersJson).append('}');
        }
    }

    private static void appendChatTools(StringBuilder out, List<LlmToolDefinition> tools){
        for(int i = 0; i < tools.size(); i++){
            if(i > 0) out.append(',');
            LlmToolDefinition tool = tools.get(i);
            out.append("{\"type\":\"function\",\"function\":{\"name\":");
            quote(out, tool.name);
            out.append(",\"description\":");
            quote(out, tool.description);
            out.append(",\"parameters\":").append(tool.parametersJson).append("}}");
        }
    }

    private static void field(StringBuilder out, String name, String value, boolean first){
        if(!first) out.append(',');
        quote(out, name);
        out.append(':');
        quote(out, value == null ? "" : value);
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
