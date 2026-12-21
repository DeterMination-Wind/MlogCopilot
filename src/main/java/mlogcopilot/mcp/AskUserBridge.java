package mlogcopilot.mcp;

import arc.func.Cons;
import arc.util.serialization.JsonValue;
import mlogcopilot.agent.PlayerQuestion;
import mlogcopilot.game.ToolResult;
import mlogcopilot.llm.JsonSupport;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.Charset;
import java.util.UUID;

/** Optional local transport for tools/ask-user.mjs. Its only capability is asking a question. */
public final class AskUserBridge implements AutoCloseable{
    private static final int MAX_REQUEST_BYTES = 8192;
    private static final long READ_DEADLINE_NANOS = 1_500_000_000L;
    private static final long WAIT_DEADLINE_NANOS = 300_000_000_000L;
    private static final Charset UTF_8 = Charset.forName("UTF-8");

    private final Cons<PlayerQuestion> dispatch;
    private final ServerSocket server;
    private final Thread worker;
    private final String token = UUID.randomUUID().toString();
    private final byte[] tokenPrefixBytes = (token + " ").getBytes(UTF_8);
    private volatile PlayerQuestion current;

    public AskUserBridge(Cons<PlayerQuestion> dispatch) throws IOException{
        this.dispatch = dispatch;
        server = new ServerSocket(0, 2, InetAddress.getByName("127.0.0.1"));
        worker = new Thread(this::listen, "MlogCopilot-AskUser");
        worker.setDaemon(true);
        worker.start();
    }

    public String connection(){
        return server.getLocalPort() + ":" + token;
    }

    private static boolean constantTimePrefixEquals(byte[] data, int length, byte[] prefix){
        if(length < prefix.length) return false;
        int diff = 0;
        for(int i = 0; i < prefix.length; i++){
            diff |= (data[i] ^ prefix[i]);
        }
        return diff == 0;
    }

    private void listen(){
        while(!server.isClosed()){
            Socket socket = null;
            PlayerQuestion localQuestion = null;
            try{
                socket = server.accept();
                if(server.isClosed()) break;
                socket.setSoTimeout(300);
                InputStream input = socket.getInputStream();
                byte[] data = new byte[MAX_REQUEST_BYTES];
                int length = 0;
                long readDeadline = System.nanoTime() + READ_DEADLINE_NANOS;
                boolean sawNewline = false;
                while(length < data.length){
                    if(System.nanoTime() > readDeadline) throw new SocketTimeoutException("Request read deadline exceeded");
                    int next;
                    try{
                        next = input.read();
                    }catch(SocketTimeoutException slice){
                        continue;
                    }
                    if(next < 0) break;
                    if(next == '\n'){
                        sawNewline = true;
                        break;
                    }
                    data[length++] = (byte)next;
                }
                if(length == data.length && !sawNewline){
                    continue;
                }
                if(!constantTimePrefixEquals(data, length, tokenPrefixBytes)){
                    continue;
                }
                String payload = new String(data, tokenPrefixBytes.length, length - tokenPrefixBytes.length, UTF_8).trim();
                ToolResult result;
                try{
                    JsonValue args = JsonSupport.parse(payload);
                    localQuestion = new PlayerQuestion(args, true);
                    current = localQuestion;
                    if(server.isClosed()) return;
                    if(dispatch != null) dispatch.get(localQuestion);
                    socket.setSoTimeout(250);
                    long start = System.nanoTime();
                    while(localQuestion.pending() && !server.isClosed() && System.nanoTime() - start < WAIT_DEADLINE_NANOS){
                        try{
                            int b = input.read();
                            if(b == -1){
                                localQuestion.dismiss("MCP client disconnected");
                            }else if(b != '\r' && b != '\n' && b != ' ' && b != '\t'){
                                localQuestion.dismiss("Unexpected input");
                            }
                        }catch(SocketTimeoutException waiting){ /* Check for answers and client cancellation. */ }
                    }
                    result = localQuestion.await(0);
                }catch(IllegalArgumentException invalid){
                    result = ToolResult.error(invalid.getMessage());
                }catch(RuntimeException malformed){
                    result = ToolResult.error("Invalid JSON request");
                }
                socket.getOutputStream().write((result.text + "\n").getBytes(UTF_8));
            }catch(InterruptedException stopped){
                return;
            }catch(IOException | RuntimeException ignored){
                // Malformed input, disconnected clients and server.close() end only this exchange.
            }finally{
                if(socket != null){
                    try{ socket.close(); }catch(IOException ignored){}
                }
                if(localQuestion != null){
                    localQuestion.dismiss("Disconnected");
                    if(current == localQuestion) current = null;
                }
            }
        }
    }

    @Override public void close(){
        try{ server.close(); }catch(IOException ignored){}
        PlayerQuestion pending = current;
        if(pending != null) pending.dismiss("MCP disabled");
        worker.interrupt();
        try{
            worker.join(200L);
        }catch(InterruptedException ignored){
            Thread.currentThread().interrupt();
        }
    }
}
