// Optional stdio adapter. Only the in-game AskUser tool is exposed.
import {createRequire} from "node:module";
import net from "node:net";

let load = createRequire(import.meta.url);
try {
    load.resolve("@modelcontextprotocol/sdk/server/mcp.js");
} catch {
    load = createRequire(new URL("../../mindustry-mcp-server/package.json", import.meta.url));
}
const {McpServer} = load("@modelcontextprotocol/sdk/server/mcp.js");
const {StdioServerTransport} = load("@modelcontextprotocol/sdk/server/stdio.js");
const {z} = load("zod");

function ask(args, signal) {
    return new Promise((resolve, reject) => {
        const target = /^([0-9]{1,5}):([a-f0-9-]{36})$/.exec(process.env.MLOG_ASK_USER || "");
        if (!target) return reject(new Error("Enable MCP in Mlog Copilot and set MLOG_ASK_USER."));
        const socket = net.createConnection({host: "127.0.0.1", port: Number(target[1])});
        const cancel = () => socket.destroy(new Error("Cancelled"));
        signal.addEventListener("abort", cancel, {once: true});
        socket.setTimeout(305000, cancel).setEncoding("utf8");
        socket.once("connect", () => socket.write(target[2] + " " + JSON.stringify(args) + "\n"));
        let response = "";
        socket.on("data", data => {
            response += data;
            if (response.length > 8192) cancel();
            else if (response.includes("\n")) {
                try { resolve(JSON.parse(response)); } catch (error) { reject(error); }
                socket.destroy();
            }
        });
        socket.once("error", reject);
        socket.once("close", () => {
            signal.removeEventListener("abort", cancel);
            reject(new Error("AskUser disconnected. Check the current in-game MCP session."));
        });
    });
}

const server = new McpServer({name: "mlog-copilot", version: "0.0.0"});
server.registerTool("ask_user", {
    description: "Ask the Mindustry player one question in the HUD. Never request secrets.",
    inputSchema: {
        question: z.string().trim().min(1).max(400),
        options: z.array(z.string().trim().min(1).max(80)).max(5).optional()
    }
}, async (args, {signal}) => {
    try {
        const result = await ask(args, signal);
        return {content: [{type: "text", text: result.answer || result.error}], isError: !!result.error};
    } catch (error) {
        return {content: [{type: "text", text: error.message}], isError: true};
    }
});
await server.connect(new StdioServerTransport());
