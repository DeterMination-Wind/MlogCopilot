package mlogcopilot.llm;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;

public final class SseHttpClient{
    public interface EventConsumer{
        void accept(String eventName, String data);
        default boolean completed(){ return false; }
    }

    private SseHttpClient(){
    }

    public static void post(LlmRequest request, String body, EventConsumer consumer) throws Exception{
        checkCancelled(request);
        String endpoint = request.endpoint.trim();
        if(endpoint.isEmpty()) throw new IOException("Provider endpoint is empty");
        URL url = new URL(endpoint);
        if(!"https".equals(url.getProtocol()) && !"http".equals(url.getProtocol())){
            throw new IOException("Expected an HTTP or HTTPS provider endpoint");
        }
        HttpURLConnection connection = (HttpURLConnection)url.openConnection();
        connection.setRequestMethod("POST");
        connection.setDoOutput(true);
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(request.timeoutMillis);
        connection.setReadTimeout(request.timeoutMillis);
        connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        connection.setRequestProperty("Accept", request.streaming ? "text/event-stream, application/json" : "application/json");
        String key = request.apiKey.trim();
        if(!key.isEmpty()) connection.setRequestProperty("Authorization", "Bearer " + key);
        for(Map.Entry<String, String> header : request.headers.entrySet()){
            connection.setRequestProperty(header.getKey(), header.getValue());
        }

        // URLConnection may block even after Thread.interrupt(). Only the caller dispatches
        // callbacks, so cancelled requests cannot deliver late tool calls to another run.
        BlockingQueue<Object> chunks = new ArrayBlockingQueue<>(16);
        Thread reader = daemon("MlogCopilot-HTTP", () -> {
            try{
                transfer(connection, body, chunks);
                chunks.put(EOF);
            }catch(InterruptedException interrupted){
                Thread.currentThread().interrupt();
            }catch(Exception error){
                try{
                    chunks.put(error);
                }catch(InterruptedException interrupted){
                    Thread.currentThread().interrupt();
                }
            }finally{
                connection.disconnect();
            }
        });
        reader.start();
        boolean finished = false;
        try{
            SseParser parser = new SseParser(consumer::accept);
            StringBuilder json = null;
            boolean first = true;
            long start = System.nanoTime();
            while(!consumer.completed()){
                checkCancelled(request);
                long remaining = request.timeoutMillis - TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
                if(remaining <= 0) throw new SocketTimeoutException("Provider timeout after " + request.timeoutMillis + " ms");
                Object next = chunks.poll(Math.min(remaining, 100), TimeUnit.MILLISECONDS);
                if(next == null) continue;
                checkCancelled(request);
                if(next == EOF){
                    finished = true;
                    if(json != null) consumer.accept("json", json.toString());
                    else parser.finish();
                    return;
                }
                if(next instanceof Exception e) throw e;
                String chunk = (String)next;
                if(first){
                    if(chunk.startsWith("\ufeff")) chunk = chunk.substring(1);
                    String trimmed = chunk.trim();
                    if(trimmed.isEmpty()) continue;
                    if(trimmed.charAt(0) == '{') json = new StringBuilder();
                    first = false;
                }
                if(json != null) json.append(chunk);
                else parser.feed(chunk);
            }
        }catch(IOException | RuntimeException failure){
            String message = failure.getMessage();
            if(!key.isEmpty() && message != null && message.contains(key)){
                throw new IOException(message.replace(key, "[redacted]"));
            }
            throw failure;
        }finally{
            if(!finished && reader.isAlive()){
                reader.interrupt();
                // disconnect() itself may block behind the read lock on some JDKs.
                daemon("MlogCopilot-disconnect", connection::disconnect).start();
            }
        }
    }

    private static final Object EOF = new Object();

    private static Thread daemon(String name, Runnable work){
        Thread thread = new Thread(work, name);
        thread.setDaemon(true);
        return thread;
    }

    private static void checkCancelled(LlmRequest request) throws InterruptedException{
        if(request.cancelled.get() || Thread.currentThread().isInterrupted()) throw new InterruptedException("Request cancelled");
    }

    private static void transfer(HttpURLConnection connection, String body, BlockingQueue<Object> chunks) throws Exception{
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        // Keep the default buffered POST so the JDK exposes 401 response bodies.
        try(OutputStream out = connection.getOutputStream()){
            out.write(bytes);
        }
        int status = connection.getResponseCode();
        if(status < 200 || status >= 300){
            String detail = errorDetail(connection.getErrorStream());
            throw new IOException("HTTP " + status + (detail.isEmpty() ? "" : " · " + detail));
        }
        String type = connection.getContentType();
        if(type != null && type.toLowerCase(Locale.ROOT).contains("text/html")){
            throw new IOException("Provider returned HTML. Check the API endpoint");
        }
        try(InputStreamReader input = new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8)){
            char[] buffer = new char[4096];
            int count;
            long total = 0;
            while((count = input.read(buffer)) >= 0){
                total += count;
                if(total > 8 * 1024 * 1024) throw new IOException("Provider response too large");
                chunks.put(new String(buffer, 0, count));
            }
        }
    }

    private static String errorDetail(InputStream input) throws IOException{
        if(input == null) return "";
        StringBuilder text = new StringBuilder();
        try(InputStreamReader reader = new InputStreamReader(input, StandardCharsets.UTF_8)){
            char[] buf = new char[1024];
            int n;
            while(text.length() < 4096 && (n = reader.read(buf)) >= 0) text.append(buf, 0, n);
        }
        String detail = text.toString().trim();
        if(detail.startsWith("{")){
            try{
                detail = ProviderStream.errorMessage(JsonSupport.parse(detail), "Provider rejected the request");
            }catch(RuntimeException malformed){
                return "Invalid error response from provider";
            }
        }
        return detail.substring(0, Math.min(detail.length(), 512));
    }
}
