package mlogcopilot.agent;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class AgentLimitsTest{
    @Test
    void defaultsLimitToolAndRepairCost(){
        AgentLimits limits = AgentLimits.defaults();
        assertEquals(8, limits.maxToolRounds);
        assertEquals(2, limits.maxRepairAttempts);
    }

    @Test
    void settingsCannotCreateAnUnboundedLoop(){
        AgentLimits limits = new AgentLimits(1000, -10, 0);
        assertEquals(100, limits.maxToolRounds);
        assertEquals(0, limits.maxRepairAttempts);
        assertEquals(1000, limits.requestTimeoutMillis);
    }
}
