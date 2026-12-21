package mlogcopilot.llm;

public final class SseParser{
    private static final int MAX_LINE_LENGTH = 1024 * 1024;
    private static final int MAX_DATA_LENGTH = 2 * 1024 * 1024;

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
                if(lineBuffer.length() >= MAX_LINE_LENGTH){
                    throw new IllegalStateException("SSE line exceeds " + MAX_LINE_LENGTH + " chars");
                }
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
            if(dataBuffer.length() + value.length() + 1 > MAX_DATA_LENGTH){
                throw new IllegalStateException("SSE event data exceeds " + MAX_DATA_LENGTH + " chars");
            }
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
