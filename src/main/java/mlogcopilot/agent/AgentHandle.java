package mlogcopilot.agent;

import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;

public final class AgentHandle{
    private final AtomicBoolean cancelled;
    private final ConcurrentLinkedQueue<String> steeringQueue = new ConcurrentLinkedQueue<>();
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

    /** Queues a mid-run steering instruction to be injected before the next model turn. */
    public boolean steer(String instruction){
        if(cancelled.get() || instruction == null) return false;
        String trimmed = instruction.trim();
        if(trimmed.isEmpty()) return false;
        steeringQueue.add(trimmed);
        return true;
    }

    String pollSteering(){
        String first = steeringQueue.poll();
        if(first == null) return null;
        StringBuilder merged = new StringBuilder(first);
        String next;
        while((next = steeringQueue.poll()) != null){
            merged.append('\n').append(next);
        }
        return merged.toString();
    }
}
