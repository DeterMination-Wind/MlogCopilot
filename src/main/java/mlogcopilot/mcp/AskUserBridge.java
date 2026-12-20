package mlogcopilot.mcp;

import arc.func.Cons;
import arc.util.serialization.JsonValue;
import mlogcopilot.agent.PlayerQuestion;
import mlogcopilot.game.ToolResult;
import mlogcopilot.llm.JsonSupport;
import java.io.*;
import java.net.*;
import java.nio.charset.Charset;
import java.util.UUID;

/** Optional local transport for tools/ask-user.mjs. Its only capability is asking a question. */
public final class AskUserBridge implements AutoCloseable{
    private final Cons<PlayerQuestion> dispatch;
    private final ServerSocket server;
    private final Thread worker;
    private static final Charset UTF_8 = Charset.forName("UTF-8");
    private final String token = UUID.randomUUID().toString();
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

    private void listen(){
        while(!server.isClosed()){
            Socket socket = null;
            try{
                socket = server.accept();
                if(server.isClosed()) break;
                socket.setSoTimeout(2500);
                InputStream input = socket.getInputStream();
                byte[] data = new byte[8192];
                int length = 0, next;
                while(length < data.length && (next = input.read()) >= 0 && next != '\n') data[length++] = (byte)next;
                if(length == data.length){ socket.getOutputStream().write((ToolResult.error("Request too large").text + "\n").getBytes(UTF_8)); continue; }
                String line = new String(data, 0, length, UTF_8);
                if(!line.startsWith(token + " ")) continue;
                ToolResult result;
                try{
                    JsonValue args = JsonSupport.parse(line.substring(token.length() + 1));
                    current = new PlayerQuestion(args, true);
                    if(server.isClosed()) return;
                    dispatch.get(current);
                    socket.setSoTimeout(250);
                    long start = System.nanoTime();
                    while(current.pending() && !server.isClosed() && System.nanoTime() - start < 300_000_000_000L){
                        try{
                            if(input.read() == -1) current.dismiss("MCP client disconnected");
                            else current.dismiss("Unexpected input");
                        }catch(SocketTimeoutException waiting){ /* Check for answers and client cancellation. */ }
                    }
                    result = current.await(0);
                }catch(IllegalArgumentException invalid){
                    result = ToolResult.error(invalid.getMessage());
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
                PlayerQuestion pending = current;
                if(pending != null) pending.dismiss("Disconnected");
                current = null;
            }
        }
    }

    @Override public void close(){
        try{ server.close(); }catch(IOException ignored){}
        PlayerQuestion pending = current;
        if(pending != null) pending.dismiss("MCP disabled");
        worker.interrupt();
    }
}
