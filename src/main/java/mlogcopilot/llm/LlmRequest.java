package mlogcopilot.llm;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

public final class LlmRequest{
    public final String endpoint;
    public final String apiKey;
    public final String model;
    public final String systemPrompt;
    public final String userPrompt;
    public final List<LlmTurn> history;
    public final String followUp;
    public final String compactedSummary;
    public final boolean streaming;
    public final int timeoutMillis;
    public final int maxOutputTokens;
    public final Double temperature;
    public final boolean thinkingEnabled;
    public final String reasoningEffort;
    public final List<LlmToolDefinition> tools;
    public final Map<String, String> headers;
    public final AtomicBoolean cancelled;

    private LlmRequest(Builder builder){
        endpoint = builder.endpoint;
        apiKey = builder.apiKey;
        model = builder.model;
        systemPrompt = builder.systemPrompt;
        userPrompt = builder.userPrompt;
        history = Collections.unmodifiableList(new ArrayList<>(builder.history));
        followUp = builder.followUp;
        compactedSummary = builder.compactedSummary;
        streaming = builder.streaming;
        timeoutMillis = builder.timeoutMillis;
        maxOutputTokens = builder.maxOutputTokens;
        temperature = builder.temperature;
        thinkingEnabled = builder.thinkingEnabled;
        reasoningEffort = builder.reasoningEffort;
        tools = Collections.unmodifiableList(new ArrayList<LlmToolDefinition>(builder.tools));
        headers = Collections.unmodifiableMap(new LinkedHashMap<String, String>(builder.headers));
        cancelled = builder.cancelled == null ? new AtomicBoolean(false) : builder.cancelled;
    }

    public Builder toBuilder(){
        return new Builder()
            .endpoint(endpoint)
            .apiKey(apiKey)
            .model(model)
            .systemPrompt(systemPrompt)
            .userPrompt(userPrompt)
            .history(history)
            .followUp(followUp)
            .compactedSummary(compactedSummary)
            .streaming(streaming)
            .timeoutMillis(timeoutMillis)
            .maxOutputTokens(maxOutputTokens)
            .temperature(temperature)
            .thinkingEnabled(thinkingEnabled)
            .reasoningEffort(reasoningEffort)
            .tools(tools)
            .headers(headers)
            .cancelled(cancelled);
    }

    public static Builder builder(){
        return new Builder();
    }

    public static final class Builder{
        private String endpoint = "";
        private String apiKey = "";
        private String model = "";
        private String systemPrompt = "";
        private String userPrompt = "";
        private final List<LlmTurn> history = new ArrayList<>();
        private String followUp = "";
        private String compactedSummary = "";
        private boolean streaming = true;
        private int timeoutMillis = 60_000;
        private int maxOutputTokens = 2048;
        private Double temperature;
        private boolean thinkingEnabled = true;
        private String reasoningEffort = "auto";
        private final List<LlmToolDefinition> tools = new ArrayList<LlmToolDefinition>();
        private final Map<String, String> headers = new LinkedHashMap<String, String>();
        private AtomicBoolean cancelled;

        public Builder endpoint(String value){ endpoint = value == null ? "" : value; return this; }
        public Builder apiKey(String value){ apiKey = value == null ? "" : value; return this; }
        public Builder model(String value){ model = value == null ? "" : value; return this; }
        public Builder systemPrompt(String value){ systemPrompt = value == null ? "" : value; return this; }
        public Builder userPrompt(String value){ userPrompt = value == null ? "" : value; return this; }
        public Builder maxOutputTokens(int value){ maxOutputTokens = Math.max(0, value); return this; }
        public Builder compactedSummary(String value){ compactedSummary = value == null ? "" : value; return this; }
        public Builder temperature(Double value){ temperature = value; return this; }
        public Builder thinkingEnabled(boolean value){ thinkingEnabled = value; return this; }
        public Builder reasoningEffort(String value){ reasoningEffort = value == null || value.length() == 0 ? "auto" : value; return this; }
        public Builder tools(List<LlmToolDefinition> value){ tools.clear(); if(value != null) tools.addAll(value); return this; }
        public Builder addTool(LlmToolDefinition value){ if(value != null) tools.add(value); return this; }
        public Builder headers(Map<String, String> value){ headers.clear(); if(value != null) headers.putAll(value); return this; }
        public Builder header(String key, String value){ if(key != null && value != null) headers.put(key, value); return this; }
        public Builder cancelled(AtomicBoolean value){ cancelled = value; return this; }
        public Builder history(List<LlmTurn> value){ history.clear(); if(value != null) history.addAll(value); return this; }
        public Builder followUp(String value){ followUp = value == null ? "" : value; return this; }
        public Builder streaming(boolean value){ streaming = value; return this; }
        public Builder timeoutMillis(long value){ timeoutMillis = (int)Math.max(1L, Math.min(Integer.MAX_VALUE, value)); return this; }
        public LlmRequest build(){ return new LlmRequest(this); }
    }
}
