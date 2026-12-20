package mlogcopilot.agent;

public final class AgentEvent{
    public final AgentPhase phase;
    public final String message;
    public final float progress;
    public final String toolName;
    public final String toolResult;
    public final String toolCallId;
    public final int promptTokens;
    public final int completionTokens;
    public final int cachedTokens;
    public final int contextWindow;

    public AgentEvent(AgentPhase phase, String message, float progress, String toolName, String toolResult){
        this(phase, message, progress, toolName, toolResult, "", 0, 0, 0, 0);
    }

    public AgentEvent(
        AgentPhase phase,
        String message,
        float progress,
        String toolName,
        String toolResult,
        String toolCallId,
        int promptTokens,
        int completionTokens,
        int cachedTokens,
        int contextWindow
    ){
        this.phase = phase;
        this.message = message == null ? "" : message;
        this.progress = Math.max(0f, Math.min(1f, progress));
        this.toolName = toolName == null ? "" : toolName;
        this.toolResult = toolResult == null ? "" : toolResult;
        this.toolCallId = toolCallId == null ? "" : toolCallId;
        this.promptTokens = Math.max(0, promptTokens);
        this.completionTokens = Math.max(0, completionTokens);
        this.cachedTokens = Math.max(0, cachedTokens);
        this.contextWindow = Math.max(0, contextWindow);
    }

    public static AgentEvent phase(AgentPhase phase, String message, float progress){
        return new AgentEvent(phase, message, progress, "", "", "", 0, 0, 0, 0);
    }

    public static AgentEvent toolCall(String toolCallId, String toolName, String message, String toolResult, float progress){
        return new AgentEvent(AgentPhase.TOOL_CALL, message, progress, toolName, toolResult, toolCallId, 0, 0, 0, 0);
    }

    public static AgentEvent usage(int promptTokens, int completionTokens, int cachedTokens, int contextWindow, float progress){
        return new AgentEvent(AgentPhase.USAGE, "", progress, "", "", "", promptTokens, completionTokens, cachedTokens, contextWindow);
    }

    public static AgentEvent thinking(String preview, float progress){
        return new AgentEvent(AgentPhase.THINKING, preview, progress, "", "", "", 0, 0, 0, 0);
    }
}
