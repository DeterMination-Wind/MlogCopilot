package mlogcopilot.agent;

import arc.util.serialization.JsonValue;
import mlogcopilot.game.ToolResult;
import mlogcopilot.llm.JsonSupport;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** One-shot handoff between a worker and the scene thread. No scene access from a worker. */
public final class PlayerQuestion{
    public final String question;
    public final List<String> options;
    public final boolean external;
    private final CountDownLatch ready = new CountDownLatch(1);
    private volatile ToolResult result;

    public PlayerQuestion(JsonValue args, boolean external){
        this.external = external;
        question = read(args == null ? null : args.get("question"), 400);
        List<String> values = new ArrayList<>();
        JsonValue choices = args.get("options");
        if(choices != null && !choices.isNull()){
            if(!choices.isArray() || choices.size > 5) throw new IllegalArgumentException("Expected up to five options");
            for(JsonValue choice : choices){
                String text = read(choice, 80);
                if(!values.contains(text)) values.add(text);
            }
        }
        options = Collections.unmodifiableList(values);
    }

    private static String read(JsonValue value, int max){
        if(value == null || !value.isString()) throw new IllegalArgumentException("Missing question or invalid option");
        String text = value.asString().trim();
        if(text.isEmpty() || text.length() > max) throw new IllegalArgumentException("Expected 1-" + max + " characters");
        return text;
    }

    public boolean pending(){
        return result == null;
    }

    public boolean answer(String text){
        if(text == null || text.trim().isEmpty() || text.length() > 1000) return false;
        JsonValue value = JsonSupport.object();
        JsonSupport.put(value, "answer", text.trim());
        return finish(ToolResult.ok(value));
    }

    public boolean dismiss(String reason){
        return finish(ToolResult.error(reason));
    }

    private synchronized boolean finish(ToolResult value){
        if(result != null) return false;
        result = value;
        ready.countDown();
        return true;
    }

    public ToolResult await(long timeoutMillis) throws InterruptedException{
        try{
            if(!ready.await(timeoutMillis, TimeUnit.MILLISECONDS)) dismiss("Player response timed out. Continue without guessing consent.");
            return result;
        }catch(InterruptedException error){
            dismiss("Cancelled");
            throw error;
        }
    }
}
