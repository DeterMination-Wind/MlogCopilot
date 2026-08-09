package mlogcopilot.agent;

import mlogcopilot.mlog.MlogValidationResult;

public final class AgentResult{
    public final boolean success;
    public final boolean cancelled;
    public final String code;
    public final String error;
    public final MlogValidationResult validation;

    private AgentResult(boolean success, boolean cancelled, String code, String error, MlogValidationResult validation){
        this.success = success;
        this.cancelled = cancelled;
        this.code = code == null ? "" : code;
        this.error = error == null ? "" : error;
        this.validation = validation;
    }

    public static AgentResult success(String code, MlogValidationResult validation){
        return new AgentResult(true, false, code, "", validation);
    }

    public static AgentResult failure(String error, String code, MlogValidationResult validation){
        return new AgentResult(false, false, code, error, validation);
    }

    public static AgentResult cancelled(){
        return new AgentResult(false, true, "", "Request cancelled", null);
    }
}
