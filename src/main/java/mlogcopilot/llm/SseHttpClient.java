package mlogcopilot.llm;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

public final class SseHttpClient{
    public interface EventConsumer{
        void accept(String eventName, String data);
    }

    private SseHttpClient(){
    }

    public static void post(LlmRequest request, String body, EventConsumer consumer) throws Exception{
        if(request.cancelled.get()) throw new IOException("request cancelled");
        if(request.endpoint.trim().length() == 0) throw new IOException("provider endpoint is empty");

        HttpURLConnection connection = (HttpURLConnection)new URL(request.endpoint).openConnection();
        try{
            connection.setRequestMethod("POST");
            connection.setDoOutput(true);
            connection.setConnectTimeout(60000);
            connection.setReadTimeout(60000);
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setRequestProperty("Accept", "text/event-stream");
            if(request.apiKey.trim().length() > 0){
                connection.setRequestProperty("Authorization", "Bearer " + request.apiKey.trim());
            }
            for(java.util.Map.Entry<String, String> header : request.headers.entrySet()){
                connection.setRequestProperty(header.getKey(), header.getValue());
            }

            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            connection.setFixedLengthStreamingMode(bytes.length);
            connection.getOutputStream().write(bytes);
            connection.getOutputStream().close();

            int status = connection.getResponseCode();
            if(status < 200 || status >= 300){
                String error = readAll(connection.getErrorStream());
                throw new IOException("provider returned HTTP " + status + (error.length() == 0 ? "" : ": " + error));
            }

            InputStream input = connection.getInputStream();
            BufferedReader reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8));
            SseParser parser = new SseParser(consumer::accept);
            char[] buffer = new char[2048];
            int count;
            while((count = reader.read(buffer)) >= 0){
                if(request.cancelled.get()) throw new IOException("request cancelled");
                parser.feed(new String(buffer, 0, count));
            }
            parser.finish();
        }finally{
            connection.disconnect();
        }
    }

    private static String readAll(InputStream input) throws IOException{
        if(input == null) return "";
        BufferedReader reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8));
        StringBuilder result = new StringBuilder();
        String line;
        while((line = reader.readLine()) != null){
            if(result.length() > 0) result.append('\n');
            result.append(line);
            if(result.length() > 8000) break;
        }
        return result.toString();
    }
}
