package mlogcopilot.llm;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** A complete assistant turn (either tool calls paired with outputs, or a conversational assistant reply). */
public final class LlmTurn{
    public final String text;
    public final List<LlmEvent> calls;
    public final List<String> outputs;
    public final String reasoningContent;
    public final String reasoningDetailsJson;
    public final List<String> responseReasoningItems;

    public LlmTurn(String text, List<LlmEvent> calls, List<String> outputs){
        this(text, calls, outputs, "", "", Collections.<String>emptyList());
    }

    public LlmTurn(String text, List<LlmEvent> calls, List<String> outputs,
                   String reasoningContent, String reasoningDetailsJson, List<String> responseReasoningItems){
        List<LlmEvent> safeCalls = calls == null ? Collections.<LlmEvent>emptyList() : calls;
        List<String> safeOutputs = outputs == null ? Collections.<String>emptyList() : outputs;
        String safeText = text == null ? "" : text;
        if(safeCalls.size() != safeOutputs.size()){
            throw new IllegalArgumentException("Each tool call needs one output");
        }
        if(safeCalls.isEmpty() && safeText.trim().isEmpty()){
            throw new IllegalArgumentException("Turn must contain assistant text or tool calls");
        }
        for(LlmEvent call : safeCalls){
            if(call.type != LlmEvent.Type.TOOL_CALL || call.name.trim().isEmpty()){
                throw new IllegalArgumentException("Expected a named tool call");
            }
        }
        this.text = safeText;
        this.calls = Collections.unmodifiableList(new ArrayList<>(safeCalls));
        this.outputs = Collections.unmodifiableList(new ArrayList<>(safeOutputs));
        this.reasoningContent = reasoningContent == null ? "" : reasoningContent;
        this.reasoningDetailsJson = reasoningDetailsJson == null ? "" : reasoningDetailsJson;
        this.responseReasoningItems = (responseReasoningItems == null || responseReasoningItems.isEmpty())
            ? Collections.<String>emptyList()
            : Collections.unmodifiableList(new ArrayList<>(responseReasoningItems));
    }
}
