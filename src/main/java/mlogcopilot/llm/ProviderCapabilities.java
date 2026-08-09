package mlogcopilot.llm;

public final class ProviderCapabilities{
    public final boolean tools;
    public final boolean jsonSchema;
    public final boolean reasoningSummary;
    public final boolean temperature;
    public final boolean reasoningControl;
    public final boolean thinkingToggle;

    public ProviderCapabilities(boolean tools, boolean jsonSchema, boolean reasoningSummary, boolean temperature){
        this(tools, jsonSchema, reasoningSummary, temperature, false, false);
    }

    public ProviderCapabilities(boolean tools, boolean jsonSchema, boolean reasoningSummary, boolean temperature, boolean reasoningControl, boolean thinkingToggle){
        this.tools = tools;
        this.jsonSchema = jsonSchema;
        this.reasoningSummary = reasoningSummary;
        this.temperature = temperature;
        this.reasoningControl = reasoningControl;
        this.thinkingToggle = thinkingToggle;
    }

    public static ProviderCapabilities responses(){
        return new ProviderCapabilities(true, true, true, true, true, false);
    }

    public static ProviderCapabilities compatible(){
        return new ProviderCapabilities(true, true, true, true);
    }

    public static ProviderCapabilities deepseek(){
        return new ProviderCapabilities(true, true, true, true, false, true);
    }

    public static ProviderCapabilities textOnly(){
        return new ProviderCapabilities(false, false, false, false);
    }
}
