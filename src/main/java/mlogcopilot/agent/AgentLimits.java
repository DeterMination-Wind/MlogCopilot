package mlogcopilot.agent;

public final class AgentLimits{
    public static final int DEFAULT_TOOL_ROUNDS = 100;
    public static final int DEFAULT_REPAIR_ATTEMPTS = 50;

    public final int maxToolRounds;
    public final int maxRepairAttempts;
    public final long requestTimeoutMillis;

    public AgentLimits(int maxToolRounds, int maxRepairAttempts, long requestTimeoutMillis){
        this.maxToolRounds = clamp(maxToolRounds, 1, 100);
        this.maxRepairAttempts = clamp(maxRepairAttempts, 0, 50);
        this.requestTimeoutMillis = Math.max(1000L, requestTimeoutMillis);
    }

    public static AgentLimits defaults(){
        return new AgentLimits(DEFAULT_TOOL_ROUNDS, DEFAULT_REPAIR_ATTEMPTS, 60000L);
    }

    private static int clamp(int value, int min, int max){
        return Math.max(min, Math.min(max, value));
    }
}
