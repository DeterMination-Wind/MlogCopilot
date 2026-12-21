package mlogcopilot.llm;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.nio.charset.Charset;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

public final class SseHttpClient{
    private static final Charset UTF_8 = Charset.forName("UTF-8");
    private static final int MAX_TRANSIENT_RETRIES = 2;
    private static final Pattern BEARER_PATTERN = Pattern.compile("Bearer\\s+[A-Za-z0-9._~+/=-]{12,}");
    private static final ExecutorService DISCONNECT_POOL = new ThreadPoolExecutor(
        0, 2, 30L, TimeUnit.SECONDS,
        new ArrayBlockingQueue<Runnable>(4),
        new ThreadFactory(){
            @Override public Thread newThread(Runnable r){
                Thread t = new Thread(r, "MlogCopilot-disconnect");
                t.setDaemon(true);
                return t;
            }
        },
        new ThreadPoolExecutor.DiscardPolicy()
    );

    public interface EventConsumer{
        void accept(String eventName, String data);
        boolean completed();
    }

    public static final class HttpStatusException extends IOException{
        public final int statusCode;
        public final long retryAfterMillis;

        public HttpStatusException(int statusCode, long retryAfterMillis, String message){
            super(message);
            this.statusCode = statusCode;
            this.retryAfterMillis = Math.max(0L, retryAfterMillis);
        }

        public boolean isTransient(){
            return statusCode == 429 || statusCode == 500 || statusCode == 502 || statusCode == 503 || statusCode == 504;
        }
    }

    private SseHttpClient(){
    }

    public static boolean isOpenCodeEndpoint(String endpoint){
        if(endpoint == null || endpoint.trim().isEmpty()) return false;
        try{
            URL url = new URL(endpoint.trim());
            return isOpenCodeHost(url.getHost());
        }catch(Exception ignored){
            return false;
        }
    }

    private static boolean isOpenCodeHost(String host){
        if(host == null || host.isEmpty()) return false;
        String lower = host.toLowerCase(Locale.ROOT);
        return "opencode.ai".equals(lower) || lower.endsWith(".opencode.ai");
    }

    private static boolean hasHeaderIgnoreCase(Map<String, String> headers, String name){
        if(headers == null || headers.isEmpty()) return false;
        for(String key : headers.keySet()){
            if(key != null && key.equalsIgnoreCase(name)) return true;
        }
        return false;
    }

    static Map<String, String> resolveOpenCodeHeaders(String endpoint, Map<String, String> existingHeaders){
        Map<String, String> extra = new LinkedHashMap<String, String>();
        if(!isOpenCodeEndpoint(endpoint)) return extra;
        if(!hasHeaderIgnoreCase(existingHeaders, "User-Agent")){
            extra.put("User-Agent", "MlogCopilot/0.3.3");
        }
        if(!hasHeaderIgnoreCase(existingHeaders, "x-opencode-client")){
            extra.put("x-opencode-client", "mlog-copilot");
        }
        if(!hasHeaderIgnoreCase(existingHeaders, "x-opencode-project")){
            extra.put("x-opencode-project", "mindustry-mlog");
        }
        if(!hasHeaderIgnoreCase(existingHeaders, "x-opencode-session")){
            extra.put("x-opencode-session", "ses_" + UUID.randomUUID().toString().replace("-", ""));
        }
        if(!hasHeaderIgnoreCase(existingHeaders, "x-opencode-request")){
            extra.put("x-opencode-request", "msg_" + UUID.randomUUID().toString().replace("-", ""));
        }
        return extra;
    }

    public static void post(LlmRequest request, String body, EventConsumer consumer) throws Exception{
        int maxRetries = (request.maxOutputTokens > 0 && request.maxOutputTokens <= 64 && request.timeoutMillis <= 30_000)
            ? 0 : MAX_TRANSIENT_RETRIES;
        long backoffMs = 800L;
        for(int attempt = 0; ; attempt++){
            checkCancelled(request);
            boolean[] emitted = {false};
            EventConsumer tracked = new EventConsumer(){
                @Override public void accept(String eventName, String data){
                    emitted[0] = true;
                    consumer.accept(eventName, data);
                }
                @Override public boolean completed(){ return consumer.completed(); }
            };
            try{
                postOnce(request, body, tracked);
                return;
            }catch(HttpStatusException httpErr){
                if(!emitted[0] && attempt < maxRetries && httpErr.isTransient()){
                    checkCancelled(request);
                    long wait = httpErr.retryAfterMillis > 0L ? Math.min(httpErr.retryAfterMillis, 10_000L) : backoffMs;
                    sleepCancellable(request, wait);
                    backoffMs = Math.min(backoffMs * 2L, 5000L);
                    continue;
                }
                throw httpErr;
            }catch(IOException ioErr){
                if(!emitted[0] && attempt < maxRetries && !(ioErr instanceof SocketTimeoutException) && isRetryableIo(ioErr)){
                    checkCancelled(request);
                    sleepCancellable(request, backoffMs);
                    backoffMs = Math.min(backoffMs * 2L, 5000L);
                    continue;
                }
                throw ioErr;
            }
        }
    }

    private static boolean isRetryableIo(IOException error){
        if(error instanceof java.net.UnknownHostException
            || error instanceof javax.net.ssl.SSLException
            || error instanceof java.net.MalformedURLException
            || error instanceof java.net.ConnectException){
            return false;
        }
        String msg = error.getMessage();
        if(msg == null) return true;
        String lower = msg.toLowerCase(Locale.ROOT);
        if(lower.contains("provider endpoint is empty")
            || lower.contains("expected an http or https")
            || lower.contains("provider returned html")
            || lower.contains("provider response too large")){
            return false;
        }
        return true;
    }

    private static void sleepCancellable(LlmRequest request, long millis) throws InterruptedException{
        long end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(Math.max(50L, millis));
        while(System.nanoTime() < end){
            checkCancelled(request);
            long remainingMs = TimeUnit.NANOSECONDS.toMillis(end - System.nanoTime());
            if(remainingMs <= 0L) break;
            Thread.sleep(Math.min(100L, remainingMs));
        }
        checkCancelled(request);
    }

    private static void postOnce(LlmRequest request, String body, EventConsumer consumer) throws Exception{
        checkCancelled(request);
        String endpoint = request.endpoint.trim();
        if(endpoint.isEmpty()) throw new IOException("Provider endpoint is empty");
        URL url = new URL(endpoint);
        if(!"https".equals(url.getProtocol()) && !"http".equals(url.getProtocol())){
            throw new IOException("Expected an HTTP or HTTPS provider endpoint");
        }
        final HttpURLConnection connection = (HttpURLConnection)url.openConnection();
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
        for(Map.Entry<String, String> header : resolveOpenCodeHeaders(endpoint, request.headers).entrySet()){
            connection.setRequestProperty(header.getKey(), header.getValue());
        }

        final AtomicBoolean disconnected = new AtomicBoolean(false);
        final Runnable safeDisconnect = new Runnable(){
            @Override public void run(){
                if(disconnected.compareAndSet(false, true)){
                    try{ connection.disconnect(); }catch(Throwable ignored){}
                }
            }
        };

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
                safeDisconnect.run();
            }
        });
        reader.start();
        boolean finished = false;
        try{
            SseParser parser = new SseParser(consumer::accept);
            StringBuilder json = null;
            boolean first = true;
            long lastActivity = System.nanoTime();
            while(!consumer.completed()){
                checkCancelled(request);
                long remaining = request.timeoutMillis - TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - lastActivity);
                if(remaining <= 0) throw new SocketTimeoutException("Provider idle timeout after " + request.timeoutMillis + " ms");
                Object next = chunks.poll(Math.min(remaining, 100), TimeUnit.MILLISECONDS);
                if(next == null) continue;
                lastActivity = System.nanoTime();
                checkCancelled(request);
                if(next == EOF){
                    finished = true;
                    if(json != null) consumer.accept("json", json.toString());
                    else parser.finish();
                    return;
                }
                if(next instanceof Exception){
                    throw (Exception)next;
                }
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
            finished = true;
        }catch(IOException | RuntimeException failure){
            String message = failure.getMessage();
            String redacted = redactSecrets(message, key);
            if(message != null && !message.equals(redacted)){
                if(failure instanceof HttpStatusException){
                    HttpStatusException he = (HttpStatusException)failure;
                    throw new HttpStatusException(he.statusCode, he.retryAfterMillis, redacted);
                }
                if(failure instanceof SocketTimeoutException){
                    throw new SocketTimeoutException(redacted);
                }
                if(failure instanceof IllegalStateException){
                    throw new IllegalStateException(redacted);
                }
                throw new IOException(redacted);
            }
            throw failure;
        }finally{
            if(!finished && reader.isAlive()){
                reader.interrupt();
                // disconnect() itself may block behind the read lock on some JDKs.
                DISCONNECT_POOL.execute(safeDisconnect);
            }
        }
    }

    public static String redactSecrets(String message, String key){
        if(message == null || message.isEmpty()) return message;
        String out = message;
        if(key != null && !key.isEmpty() && out.contains(key)){
            out = out.replace(key, "[redacted]");
        }
        if(out.contains("Bearer ")){
            out = BEARER_PATTERN.matcher(out).replaceAll("Bearer [redacted]");
        }
        return out;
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
        byte[] bytes = body.getBytes(UTF_8);
        // Keep the default buffered POST so the JDK exposes 401 response bodies.
        try(OutputStream out = connection.getOutputStream()){
            out.write(bytes);
        }
        int status = connection.getResponseCode();
        if(status < 200 || status >= 300){
            String detail = errorDetail(connection.getErrorStream());
            long retryAfter = parseRetryAfterMillis(connection.getHeaderField("Retry-After"));
            throw new HttpStatusException(status, retryAfter, "HTTP " + status + (detail.isEmpty() ? "" : " · " + detail));
        }
        String type = connection.getContentType();
        if(type != null && type.toLowerCase(Locale.ROOT).contains("text/html")){
            throw new IOException("Provider returned HTML. Check the API endpoint");
        }
        try(InputStreamReader input = new InputStreamReader(connection.getInputStream(), UTF_8)){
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

    private static long parseRetryAfterMillis(String header){
        if(header == null) return 0L;
        String trimmed = header.trim();
        if(trimmed.isEmpty()) return 0L;
        try{
            double seconds = Double.parseDouble(trimmed);
            return seconds > 0 ? (long)(seconds * 1000.0) : 0L;
        }catch(NumberFormatException ignored){
        }
        try{
            SimpleDateFormat rfc7231 = new SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US);
            rfc7231.setTimeZone(TimeZone.getTimeZone("GMT"));
            Date parsed = rfc7231.parse(trimmed);
            if(parsed != null){
                long delta = parsed.getTime() - System.currentTimeMillis();
                return delta > 0L ? Math.min(delta, 10_000L) : 0L;
            }
        }catch(ParseException ignored){
        }
        return 0L;
    }

    private static String errorDetail(InputStream input) throws IOException{
        if(input == null) return "";
        StringBuilder text = new StringBuilder();
        try(InputStreamReader reader = new InputStreamReader(input, UTF_8)){
            char[] buf = new char[1024];
            int n;
            while(text.length() < 4096 && (n = reader.read(buf)) >= 0) text.append(buf, 0, n);
        }
        String detail = text.toString().trim();
        if(detail.startsWith("{")){
            try{
                detail = ProviderStream.errorMessage(JsonSupport.parse(detail), "Provider rejected the request");
            }catch(RuntimeException malformed){
                detail = detail.replace('\r', ' ').replace('\n', ' ');
            }
        }
        return detail.substring(0, Math.min(detail.length(), 512));
    }
}
