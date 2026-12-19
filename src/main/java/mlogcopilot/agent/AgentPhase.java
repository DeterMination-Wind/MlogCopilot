package mlogcopilot.agent;

public enum AgentPhase{
    COLLECT_CONTEXT,
    ANALYZE,
    TOOL_CALL,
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
