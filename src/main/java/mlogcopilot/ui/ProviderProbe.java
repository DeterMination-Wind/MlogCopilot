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

    private ProviderProbe(){
    }

    /** Empty means the selected model produced a text response. */
    static String run(LlmProvider provider, LlmRequest request){
        boolean[] text = {false};
        String[] error = {""};
        try{
            provider.stream(request, event -> {
                if(event.type == LlmEvent.Type.TEXT_DELTA && !event.text.trim().isEmpty()) text[0] = true;
                if(event.type == LlmEvent.Type.ERROR) error[0] = classify(event.text);
            });
        }catch(SocketTimeoutException timeout){
            return "test-timeout";
        }catch(Exception failure){
            return classify(failure.getMessage());
        }
        if(!error[0].isEmpty()) return error[0];
        return text[0] ? "" : "test-empty";
    }

    private static String classify(String message){
        Matcher matcher = httpStatus.matcher(message == null ? "" : message);
        if(!matcher.find()) return "test-failed";
        switch(matcher.group(1)){
            case "401":
            case "403": return "test-auth";
            case "429": return "test-limit";
            case "400":
            case "404":
            case "422": return "test-config";
            default: return "test-failed";
        }
    }
}
