package mlogcopilot.mcp;

import mlogcopilot.agent.PlayerQuestion;
import mlogcopilot.llm.JsonSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** Uses a fresh loopback session and a queue in place of the game scene. No Node runtime required. */
@Timeout(12)
class AskUserBridgeTest{
    private final BlockingQueue<PlayerQuestion> questions = new LinkedBlockingQueue<>();
    private AskUserBridge bridge;
    private String token;
    private int port;

    @BeforeEach void open() throws IOException{
        bridge = new AskUserBridge(questions::add);
        String[] parts = bridge.connection().split(":");
        port = Integer.parseInt(parts[0]);
        token = parts[1];
    }

    @AfterEach void close(){
        if(bridge != null) bridge.close();
    }

    @Test void wrongTokenIsRejectedAndTheNextRequestStillWorks() throws Exception{
        String invalid = (token.startsWith("0") ? "1" : "0") + token.substring(1);
        try(Socket socket = send(invalid, "{\"question\":\"unauthorized\"}")){
            assertNull(response(socket));
        }
        assertTrue(questions.isEmpty());
        try(Socket socket = send(token, "{\"question\":\"选择矿物\",\"options\":[\"铜\",\"铅\",\"铜\"]}")){
            PlayerQuestion prompt = takeQuestion();
            assertTrue(prompt.external);
            assertEquals("选择矿物", prompt.question);
            assertEquals(List.of("铜", "铅"), prompt.options);
            String answer = "换行\n带引号 \"铅\"";
            assertTrue(prompt.answer(answer));
            assertFalse(prompt.dismiss("too late"));
            assertEquals(answer, JsonSupport.parse(response(socket)).getString("answer"));
        }
    }

    @Test void invalidQuestionsAndSkippedQuestionsAreErrors() throws Exception{
        try(Socket socket = send(token, "{\"question\":\"  \"}")){
            assertFalse(JsonSupport.parse(response(socket)).getString("error").isEmpty());
            assertTrue(questions.isEmpty());
        }
        try(Socket socket = send(token, "{\"question\":\"skip this\"}")){
            PlayerQuestion prompt = takeQuestion();
            assertTrue(prompt.dismiss("Skipped"));
            assertFalse(prompt.answer("late"));
            assertEquals("Skipped", JsonSupport.parse(response(socket)).getString("error"));
        }
    }

    @Test void disconnectReleasesThePromptAndTheNextClientCanAsk() throws Exception{
        PlayerQuestion abandoned;
        try(Socket client = send(token, "{\"question\":\"leave\"}")){
            abandoned = takeQuestion();
            assertTrue(abandoned.pending());
        }
        // The bridge serializes requests. Dispatching a second question proves the first one was released.
        try(Socket client = send(token, "{\"question\":\"retry\"}")){
            PlayerQuestion next = takeQuestion();
            assertFalse(abandoned.pending());
            assertFalse(abandoned.await(0).success);
            assertEquals("retry", next.question);
            next.answer("OK");
            assertEquals("OK", JsonSupport.parse(response(client)).getString("answer"));
        }
    }

    @Test void disablingTheBridgeClosesThePendingPrompt() throws Exception{
        try(Socket client = send(token, "{\"question\":\"close now\"}")){
            PlayerQuestion prompt = takeQuestion();
            bridge.close();
            assertFalse(prompt.pending());
            assertFalse(prompt.answer("late"));
            assertFalse(prompt.await(0).success);
        }
    }

    private Socket send(String credential, String json) throws IOException{
        Socket socket = new Socket();
        try{
            socket.connect(new InetSocketAddress("127.0.0.1", port), 2500);
            socket.setSoTimeout(3000);
            socket.getOutputStream().write((credential + " " + json + "\n").getBytes(StandardCharsets.UTF_8));
            return socket;
        }catch(IOException error){
            socket.close();
            throw error;
        }
    }

    private static String response(Socket socket) throws IOException{
        return new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8)).readLine();
    }

    private PlayerQuestion takeQuestion() throws InterruptedException{
        PlayerQuestion prompt = questions.poll(3, TimeUnit.SECONDS);
        assertNotNull(prompt, "Expected an in-game question");
        return prompt;
    }
}
