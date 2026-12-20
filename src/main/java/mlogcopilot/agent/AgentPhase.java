package mlogcopilot.agent;

public enum AgentPhase{
    COLLECT_CONTEXT,
    ANALYZE,
    THINKING,
    TOOL_CALL,
    COMPACT,
    USAGE,
    STEER,
    PLAN,
    WAITING,
    OUTPUT,
    GENERATE,
    VALIDATE,
    REPAIR,
    PREVIEW,
    DONE,
    ERROR,
    CANCELLED
}
