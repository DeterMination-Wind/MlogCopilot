package mlogcopilot.agent;

import mlogcopilot.mlog.MlogValidationResult;

public final class AgentResult{
    public final boolean success, cancelled;
    public final String code, error, report;
    public final MlogValidationResult validation;

    private AgentResult(boolean success, boolean cancelled, String code, String error, String report, MlogValidationResult validation){
        this.success = success;
        this.cancelled = cancelled;
        this.code = code == null ? "" : code;
        this.error = error == null ? "" : error;
        this.report = report;
        this.validation = validation;
    }

    public static AgentResult success(String code, MlogValidationResult validation){
        return new AgentResult(true, false, code, "", "", validation);
    }

    public static AgentResult analysis(String code, String report){
        return new AgentResult(true, false, code, "", report, null);
    }

    public static AgentResult failure(String error, String code, MlogValidationResult validation){
        return new AgentResult(false, false, code, error, "", validation);
    }

    public static AgentResult cancelled(){
        return cancelled("");
    }

    public static AgentResult cancelled(String code){
        return new AgentResult(false, true, code, "Request cancelled", "", null);
    }
}
