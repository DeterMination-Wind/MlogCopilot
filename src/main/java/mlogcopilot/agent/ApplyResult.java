package mlogcopilot.agent;

public final class ApplyResult{
    public final ApplyStatus status;
    public final String message;
    private final Runnable undoAction;

    ApplyResult(ApplyStatus status, String message, Runnable undoAction){
        this.status = status;
        this.message = message == null ? "" : message;
        this.undoAction = undoAction;
    }

    public boolean isSuccess(){
        return status == ApplyStatus.SUCCESS || status == ApplyStatus.UNKNOWN;
    }

    public boolean undo(){
        if(undoAction == null) return false;
        try{
            undoAction.run();
            return true;
        }catch(Throwable ignored){
            return false;
        }
    }
}
