package mlogcopilot.llm;

import java.util.ArrayList;
import java.util.List;

public final class SseParser{
    public interface Listener{
        void onEvent(String eventName, String data);
    }

    private final Listener listener;
    private final StringBuilder lineBuffer = new StringBuilder();
    private final StringBuilder dataBuffer = new StringBuilder();
    private String eventName = "";

    public SseParser(Listener listener){
        this.listener = listener;
    }

    public void feed(CharSequence chunk){
        if(chunk == null) return;
        for(int i = 0; i < chunk.length(); i++){
            char c = chunk.charAt(i);
            if(c == '\n'){
                consumeLine(lineBuffer.toString());
                lineBuffer.setLength(0);
            }else if(c != '\r'){
                lineBuffer.append(c);
            }
        }
    }

    public void finish(){
        if(lineBuffer.length() > 0) consumeLine(lineBuffer.toString());
        dispatch();
    }

    private void consumeLine(String line){
        if(line.length() == 0){
            dispatch();
            return;
        }
        if(line.charAt(0) == ':') return;

        int separator = line.indexOf(':');
        String field = separator < 0 ? line : line.substring(0, separator);
        String value = separator < 0 ? "" : line.substring(separator + 1);
        if(value.startsWith(" ")) value = value.substring(1);

        if("event".equals(field)){
            eventName = value;
        }else if("data".equals(field)){
            if(dataBuffer.length() > 0) dataBuffer.append('\n');
            dataBuffer.append(value);
        }
    }

    private void dispatch(){
        if(dataBuffer.length() == 0 && eventName.length() == 0) return;
        if(listener != null) listener.onEvent(eventName, dataBuffer.toString());
        eventName = "";
        dataBuffer.setLength(0);
    }
}
