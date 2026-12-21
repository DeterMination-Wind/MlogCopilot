package mlogcopilot.llm;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

public final class OpenAIJson{
    private static final Pattern OPENAI_O_SERIES = Pattern.compile("(^|[/_:-])(o1|o3|o4)([/_:-]|$)");

    private OpenAIJson(){
    }

    public static String synthesizeReasoningItem(String reasoningText){
        StringBuilder sb = new StringBuilder("{\"type\":\"reasoning\",\"content\":[{\"type\":\"reasoning_text\",\"text\":");
        quote(sb, reasoningText == null ? "" : reasoningText);
        return sb.append("}]}").toString();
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
                if(!turn.calls.isEmpty()){
                    boolean hasPerCallContext = false;
                    for(LlmEvent call : turn.calls){
                        if(!call.responseContext.isEmpty()){
                            hasPerCallContext = true;
                            break;
                        }
                    }
                    if(!hasPerCallContext){
                        appendTurnResponseReasoning(json, turn);
                    }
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
                }else{
                    appendTurnResponseReasoning(json, turn);
                    if(!turn.text.isEmpty()){
                        json.append(',');
                        message(json, "assistant", turn.text);
                    }
                    if(!turn.outputs.isEmpty() && !turn.outputs.get(0).isEmpty()){
                        json.append(',');
                        message(json, "user", turn.outputs.get(0));
                    }
                }
            }
            finishHistory(json, request);
        }
        return finishRequest(json, request, capabilities, true, false);
    }

    private static void appendTurnResponseReasoning(StringBuilder json, LlmTurn turn){
        List<String> items = turn.responseReasoningItems;
        if(items != null && !items.isEmpty()){
            for(String item : items){
                if(item != null && !item.isEmpty()){
                    json.append(',').append(item);
                }
            }
            return;
        }
        String fallbackText = turn.reasoningContent;
        if((fallbackText == null || fallbackText.isEmpty()) && !turn.calls.isEmpty()){
            fallbackText = turn.calls.get(0).chatContext;
        }
        if(fallbackText != null && !fallbackText.isEmpty()){
            json.append(',').append(synthesizeReasoningItem(fallbackText));
        }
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
        boolean needsEmptyReasoningFallback = request.thinkingEnabled
            && (capabilities.thinkingToggle || isReasoningPassbackModelOrEndpoint(request));
        for(LlmTurn turn : request.history){
            json.append(",{\"role\":\"assistant\"");
            field(json, "content", turn.text);

            String reasoningText = turn.reasoningContent;
            if(reasoningText.isEmpty() && !turn.calls.isEmpty()){
                reasoningText = turn.calls.get(0).chatContext;
            }
            String reasoningDetails = turn.reasoningDetailsJson;
            if(reasoningDetails.isEmpty() && !turn.calls.isEmpty()){
                reasoningDetails = turn.calls.get(0).reasoningDetailsJson;
            }

            if(!reasoningDetails.isEmpty()){
                json.append(",\"reasoning_details\":").append(reasoningDetails);
            }
            if(!reasoningText.isEmpty()){
                field(json, "reasoning_content", reasoningText);
            }else if(reasoningDetails.isEmpty() && !turn.calls.isEmpty() && needsEmptyReasoningFallback){
                // DeepSeek / Kimi / GLM thinking + tools reject assistant tool_calls messages missing reasoning_content.
                field(json, "reasoning_content", "");
            }

            if(!turn.calls.isEmpty()){
                json.append(",\"tool_calls\":[");
                for(int i = 0; i < turn.calls.size(); i++){
                    LlmEvent call = turn.calls.get(i);
                    if(i > 0) json.append(',');
                    json.append("{\"type\":\"function\"");
                    field(json, "id", call.id);
                    json.append(",\"function\":{\"name\":");
                    quote(json, call.name);
                    field(json, "arguments", call.arguments);
                    json.append('}');
                    if(!call.toolExtraJson.isEmpty()){
                        // Gemini 2.5/3 & Vertex AI OpenAI-compatible endpoints require tool_calls[].extra_content verbatim.
                        json.append(",\"extra_content\":").append(call.toolExtraJson);
                    }
                    json.append('}');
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
            String tokenField;
            if(responses){
                tokenField = ",\"max_output_tokens\":";
            }else if(usesMaxCompletionTokens(request)){
                tokenField = ",\"max_completion_tokens\":";
            }else{
                tokenField = ",\"max_tokens\":";
            }
            out.append(tokenField).append(request.maxOutputTokens);
        }
        if(capabilities.reasoningControl && request.thinkingEnabled && !"auto".equalsIgnoreCase(request.reasoningEffort)){
            out.append(responses ? ",\"reasoning\":{\"effort\":" : ",\"reasoning_effort\":");
            quote(out, request.reasoningEffort);
            if(responses) out.append('}');
        }else if(responses && capabilities.reasoningControl && !request.thinkingEnabled && isDeepSeek(request)){
            // DeepSeek V4 Responses API disables thinking via reasoning.effort = "none".
            out.append(",\"reasoning\":{\"effort\":\"none\"}");
        }else if(!responses && (capabilities.thinkingToggle || isDeepSeek(request) || isGlmThinkingModel(request))){
            out.append(",\"thinking\":{\"type\":\"")
                .append(request.thinkingEnabled ? "enabled" : "disabled")
                .append("\"}");
            if(request.thinkingEnabled && isZhipuEndpoint(request)){
                out.append(",\"clear_thinking\":false");
            }
        }else if(!responses && isDashScopeEndpoint(request)){
            out.append(",\"enable_thinking\":").append(request.thinkingEnabled);
        }
        if(!responses && request.thinkingEnabled && isMiniMaxEndpoint(request)){
            out.append(",\"reasoning_split\":true");
        }
        if(capabilities.temperature && request.temperature != null
            && !Double.isNaN(request.temperature.doubleValue()) && !Double.isInfinite(request.temperature.doubleValue())
            && !rejectsCustomTemperature(request)){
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

    private static String lower(String value){
        return value == null ? "" : value.toLowerCase(Locale.ROOT);
    }

    static boolean isDeepSeek(LlmRequest request){
        String m = lower(request.model);
        String e = lower(request.endpoint);
        return m.contains("deepseek") || e.contains("api.deepseek.com");
    }

    private static boolean isGlmThinkingModel(LlmRequest request){
        String m = lower(request.model);
        return m.contains("glm-4.5") || m.contains("glm-4.6") || m.contains("glm-4.7") || m.contains("glm-5");
    }

    private static boolean isZhipuEndpoint(LlmRequest request){
        String e = lower(request.endpoint);
        return e.contains("bigmodel.cn") || e.contains("api.z.ai") || e.contains("open.z.ai");
    }

    private static boolean isDashScopeEndpoint(LlmRequest request){
        return lower(request.endpoint).contains("dashscope.aliyuncs.com");
    }

    private static boolean isMiniMaxEndpoint(LlmRequest request){
        String e = lower(request.endpoint);
        return e.contains("minimax.io") || e.contains("minimaxi.com") || e.contains("minimax.chat");
    }

    private static boolean isKimiModelOrEndpoint(LlmRequest request){
        String m = lower(request.model);
        String e = lower(request.endpoint);
        return m.contains("kimi") || e.contains("moonshot.cn") || e.contains("moonshot.ai") || e.contains("kimi.com");
    }

    private static boolean isReasoningPassbackModelOrEndpoint(LlmRequest request){
        return isDeepSeek(request) || isKimiModelOrEndpoint(request) || isGlmThinkingModel(request) || isZhipuEndpoint(request);
    }

    private static boolean usesMaxCompletionTokens(LlmRequest request){
        String m = lower(request.model);
        return OPENAI_O_SERIES.matcher(m).find() || m.contains("gpt-5");
    }

    private static boolean rejectsCustomTemperature(LlmRequest request){
        String m = lower(request.model);
        if(OPENAI_O_SERIES.matcher(m).find() || m.contains("gpt-5")) return true;
        if(m.contains("kimi-k2.5") || m.contains("kimi-k3")) return true;
        if(m.contains("deepseek-reasoner")) return true;
        return false;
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
