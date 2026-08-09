package mlogcopilot.agent;

import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;

public final class AgentHandle{
    private final AtomicBoolean cancelled;
    private volatile Future<?> future;

    AgentHandle(AtomicBoolean cancelled){
        this.cancelled = cancelled;
    }

    void future(Future<?> value){
        future = value;
    }

    public void cancel(){
        cancelled.set(true);
        Future<?> value = future;
        if(value != null) value.cancel(true);
    }

    public boolean isCancelled(){
        return cancelled.get();
    }
}
