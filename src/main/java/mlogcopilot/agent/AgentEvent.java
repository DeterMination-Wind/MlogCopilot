package mlogcopilot.agent;

public final class AgentEvent{
    public final AgentPhase phase;
    public final String message;
    public final float progress;
    public final String toolName;
    public final String toolResult;

    public AgentEvent(AgentPhase phase, String message, float progress, String toolName, String toolResult){
        this.phase = phase;
        this.message = message == null ? "" : message;
        this.progress = Math.max(0f, Math.min(1f, progress));
        this.toolName = toolName == null ? "" : toolName;
        this.toolResult = toolResult == null ? "" : toolResult;
    }

    public static AgentEvent phase(AgentPhase phase, String message, float progress){
        return new AgentEvent(phase, message, progress, "", "");
    }
}
