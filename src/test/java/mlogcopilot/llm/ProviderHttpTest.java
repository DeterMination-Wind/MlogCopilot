package mlogcopilot.llm;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class ProviderHttpTest{
    private HttpServer server;
    private LlmRequest request;

    @BeforeEach
    void start() throws IOException{
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.start();
        request = LlmRequest.builder().model("local")
            .endpoint("http://127.0.0.1:" + server.getAddress().getPort() + "/model")
            .apiKey("local-test-key").timeoutMillis(5000).userPrompt("你好").build();
    }

    @AfterEach
    void stop(){
        server.stop(0);
    }

    @Test
    void handlesJsonWhenServerIgnoresStreamFlag() throws Exception{
        AtomicReference<String> body = new AtomicReference<>();
        AtomicReference<String> authorization = new AtomicReference<>();
        server.createContext("/model", exchange -> {
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            send(exchange, 200, "application/json", """
                {
                  "choices": [
                    {"message":{"content":"你好，世界"},"finish_reason":"stop"}
                  ]
                }
                """);
        });
        List<LlmEvent> events = new ArrayList<>();
        new OpenAICompatibleProvider().stream(request, events::add);
        assertEquals("Bearer local-test-key", authorization.get());
        assertTrue(body.get().contains("你好"));
        assertEquals("你好，世界", events.get(0).text);
        assertEquals(LlmEvent.Type.DONE, events.get(1).type);
    }

    @Test
    void responsesSseIsDispatchedInOrder() throws Exception{
        server.createContext("/model", exchange -> send(exchange, 200, "text/event-stream", """
            : ping

            data: {"type":"response.output_text.delta","delta":"Mlog"}

            event: response.completed
            data: {"response":{"status":"completed"}}

            data: [DONE]

            """));
        List<LlmEvent> events = new ArrayList<>();
        new OpenAIResponsesProvider().stream(request, events::add);
        assertEquals(2, events.size());
        assertEquals("Mlog", events.get(0).text);
        assertEquals(LlmEvent.Type.DONE, events.get(1).type);
    }

    @Test
    void rejectsRedirectsAndMasksApiKey(){
        AtomicBoolean followed = new AtomicBoolean();
        server.createContext("/redirect", exchange -> {
            followed.set(true);
            send(exchange, 200, "text/plain", "unexpected");
        });
        server.createContext("/model", exchange -> {
            exchange.getResponseHeaders().add("Location", "/redirect");
            send(exchange, 307, "application/json", "{}");
        });
        IOException redirect = assertThrows(IOException.class, () -> new OpenAICompatibleProvider().stream(request, event -> fail()));
        assertTrue(redirect.getMessage().contains("307"));
        assertFalse(followed.get());
        server.removeContext("/model");
        server.createContext("/model", exchange ->
            send(exchange, 401, "application/json", "{\"error\":{\"message\":\"invalid key local-test-key\"}}"));
        IOException failure = assertThrows(IOException.class, () -> new OpenAICompatibleProvider().stream(request, event -> fail()));
        assertTrue(failure.getMessage().contains("401"));
        assertTrue(failure.getMessage().contains("invalid key"));
        assertFalse(failure.getMessage().contains("local-test-key"));
    }

    @Test
    void cancellingWhileWaitingForHeadersDoesNotWaitForSocketTimeout() throws Exception{
        CountDownLatch connected = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        server.createContext("/model", exchange -> {
            connected.countDown();
            waitFor(release);
            exchange.close();
        });
        FutureTask<Void> pending = new FutureTask<>(() -> {
            new OpenAICompatibleProvider().stream(request, event -> fail());
            return null;
        });
        try{
            new Thread(pending).start();
            assertTrue(connected.await(3, TimeUnit.SECONDS));
            request.cancelled.set(true);
            ExecutionException error = assertThrows(ExecutionException.class, () -> pending.get(2, TimeUnit.SECONDS));
            assertInstanceOf(InterruptedException.class, error.getCause());
        }finally{
            release.countDown();
        }
    }

    @Test
    void deadlineIsEnforcedOnStalledConnection(){
        CountDownLatch release = new CountDownLatch(1);
        server.createContext("/model", exchange -> {
            waitFor(release);
            exchange.close();
        });
        try{
            LlmRequest shortRequest = request.toBuilder().timeoutMillis(150).build();
            assertThrows(SocketTimeoutException.class, () -> new OpenAIResponsesProvider().stream(shortRequest, event -> fail()));
        }finally{
            release.countDown();
        }
    }

    private static void waitFor(CountDownLatch latch){
        try{
            latch.await(8, TimeUnit.SECONDS);
        }catch(InterruptedException interrupted){
            Thread.currentThread().interrupt();
        }
    }

    private static void send(HttpExchange exchange, int status, String type, String text) throws IOException{
        byte[] data = text.getBytes(StandardCharsets.UTF_8);
        try(exchange){
            exchange.getResponseHeaders().set("Content-Type", type);
            exchange.sendResponseHeaders(status, data.length);
            exchange.getResponseBody().write(data);
        }
    }
}
