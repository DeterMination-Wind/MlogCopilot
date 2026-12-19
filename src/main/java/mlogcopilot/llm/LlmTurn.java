package mlogcopilot.llm;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** A complete assistant tool turn. Keep calls paired with outputs in received order. */
public final class LlmTurn{
    public final String text;
    public final List<LlmEvent> calls;
    public final List<String> outputs;

    public LlmTurn(String text, List<LlmEvent> calls, List<String> outputs){
        if(calls.isEmpty() || calls.size() != outputs.size()){
            throw new IllegalArgumentException("Each tool call needs one output");
        }
        for(LlmEvent call : calls){
            if(call.type != LlmEvent.Type.TOOL_CALL || call.name.trim().isEmpty()){
                throw new IllegalArgumentException("Expected a named tool call");
            }
        }
        this.text = text == null ? "" : text;
        this.calls = Collections.unmodifiableList(new ArrayList<>(calls));
        this.outputs = Collections.unmodifiableList(new ArrayList<>(outputs));
    }
}
