package mlogcopilot.ui;

import mlogcopilot.llm.LlmEvent;
import mlogcopilot.llm.LlmProvider;
import mlogcopilot.llm.LlmRequest;

import java.net.SocketTimeoutException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Runs only on explicit request. Never send a processor snapshot or echo a server error body. */
final class ProviderProbe{
    private static final Pattern httpStatus = Pattern.compile("\\bHTTP\\s+(\\d{3})\\b", Pattern.CASE_INSENSITIVE);

    static final class Outcome{
        final String key;
        final int httpStatus;
        Outcome(String key, int httpStatus){
            this.key = key == null ? "" : key;
            this.httpStatus = httpStatus;
        }
        boolean ok(){ return key.isEmpty(); }
    }

    private ProviderProbe(){
    }

    /** Empty means the selected model produced a text response. */
    static String run(LlmProvider provider, LlmRequest request){
        return runDetailed(provider, request).key;
    }

    static Outcome runDetailed(LlmProvider provider, LlmRequest request){
        boolean[] text = {false};
        Outcome[] error = {null};
        try{
            provider.stream(request, event -> {
                if(event.type == LlmEvent.Type.TEXT_DELTA && !event.text.trim().isEmpty()) text[0] = true;
                if(event.type == LlmEvent.Type.ERROR) error[0] = classifyDetailed(event.text);
            });
        }catch(SocketTimeoutException timeout){
            return new Outcome("test-timeout", 0);
        }catch(Exception failure){
            return classifyDetailed(failure.getMessage());
        }
        if(error[0] != null && !error[0].ok()) return error[0];
        return text[0] ? new Outcome("", 0) : new Outcome("test-empty", 0);
    }

    private static Outcome classifyDetailed(String message){
        String safe = message == null ? "" : message;
        if(safe.contains("Incomplete chat response") && safe.contains("length")){
            return new Outcome("test-empty", 0);
        }
        Matcher matcher = httpStatus.matcher(safe);
        if(!matcher.find()) return new Outcome("test-failed", 0);
        int code = 0;
        try{ code = Integer.parseInt(matcher.group(1)); }catch(NumberFormatException ignored){}
        switch(matcher.group(1)){
            case "401":
            case "403": return new Outcome("test-auth", code);
            case "429": return new Outcome("test-limit", code);
            case "400":
            case "404":
            case "422": return new Outcome("test-config", code);
            default: return new Outcome("test-failed", code);
        }
    }
}
