package mlogcopilot.llm;

public final class SseParser{
    public interface Listener{
        void onEvent(String eventName, String data);
    }

    private final Listener listener;
    private final StringBuilder lineBuffer = new StringBuilder();
    private final StringBuilder dataBuffer = new StringBuilder();
    private String eventName = "";
    private boolean start = true, carriageReturn, hasData;

    public SseParser(Listener listener){
        this.listener = listener;
    }

    public void feed(CharSequence chunk){
        if(chunk == null) return;
        for(int i = 0; i < chunk.length(); i++){
            char c = chunk.charAt(i);
            if(start){
                start = false;
                if(c == '\ufeff') continue;
            }
            boolean skipLf = carriageReturn && c == '\n';
            carriageReturn = c == '\r';
            if(skipLf) continue;
            if(c == '\n' || c == '\r'){
                consumeLine(lineBuffer.toString());
                lineBuffer.setLength(0);
            }else{
                lineBuffer.append(c);
            }
        }
    }

    public void finish(){
        if(lineBuffer.length() > 0){
            consumeLine(lineBuffer.toString());
            lineBuffer.setLength(0);
        }
        dispatch();
    }

    private void consumeLine(String line){
        if(line.isEmpty()){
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
            if(hasData) dataBuffer.append('\n');
            hasData = true;
            dataBuffer.append(value);
        }
    }

    private void dispatch(){
        if(hasData && listener != null) listener.onEvent(eventName, dataBuffer.toString());
        eventName = "";
        dataBuffer.setLength(0);
        hasData = false;
    }
}
