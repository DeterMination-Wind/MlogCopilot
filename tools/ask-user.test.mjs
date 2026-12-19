// Run from MlogCopilot with: node --test tools/ask-user.test.mjs
// Launch the actual stdio server, with an ephemeral loopback peer in place of the game.
import assert from "node:assert/strict";
import {spawn} from "node:child_process";
import {randomUUID} from "node:crypto";
import {once} from "node:events";
import {createServer} from "node:net";
import {createInterface} from "node:readline";
import {test} from "node:test";
import {fileURLToPath} from "node:url";

test("stdio AskUser handshake, UTF-8 answer, skip, disconnect and cancellation", {timeout: 15000}, async t => {
    const token = randomUUID();
    const clients = new Set();
    const peer = createServer(socket => {
        clients.add(socket);
        socket.once("close", () => clients.delete(socket));
        socket.on("error", () => socket.destroy());
    });
    peer.listen(0, "127.0.0.1");
    await once(peer, "listening");
    const adapter = spawn(process.execPath, [fileURLToPath(new URL("ask-user.mjs", import.meta.url))], {
        env: {...process.env, MLOG_ASK_USER: peer.address().port + ":" + token},
        stdio: ["pipe", "pipe", "inherit"]
    });
    t.after(() => {
        adapter.kill();
        for(const socket of clients) socket.destroy();
        peer.close();
    });

    const lines = createInterface({input: adapter.stdout})[Symbol.asyncIterator]();
    const send = message => adapter.stdin.write(JSON.stringify({jsonrpc: "2.0", ...message}) + "\n");
    async function receive(id){
        const {value, done} = await lines.next();
        assert.equal(done, false, "Unexpected end of MCP output");
        const message = JSON.parse(value);
        assert.equal(message.jsonrpc, "2.0");
        assert.equal(message.id, id);
        assert.equal(message.error, undefined, JSON.stringify(message.error));
        return message.result;
    }

    send({id: 1, method: "initialize", params: {
        protocolVersion: "2025-06-18", capabilities: {}, clientInfo: {name: "test", version: "1"}
    }});
    const init = await receive(1);
    assert.equal(init.serverInfo.name, "mlog-copilot");
    assert.ok(init.capabilities.tools);
    send({method: "notifications/initialized"});
    send({id: 2, method: "tools/list"});
    const {tools} = await receive(2);
    assert.deepEqual(tools.map(tool => tool.name), ["ask_user"]);
    assert.deepEqual(tools[0].inputSchema.required, ["question"]);

    async function call(id, args){
        const connection = once(peer, "connection");
        send({id, method: "tools/call", params: {name: "ask_user", arguments: args}});
        const [socket] = await connection;
        const request = createInterface({input: socket});
        const [line] = await once(request, "line");
        request.close();
        socket.resume();
        assert.equal(line.slice(0, token.length + 1), token + " ");
        assert.deepEqual(JSON.parse(line.slice(token.length + 1)), args);
        return socket;
    }

    const answered = await call(3, {question: "选择矿物", options: ["铜", "铅"]});
    const reply = "自定义回答\n含有 \"引号\"";
    const bytes = Buffer.from(JSON.stringify({answer: reply}) + "\n");
    answered.write(bytes.subarray(0, 12));
    answered.end(bytes.subarray(12));
    const success = await receive(3);
    assert.equal(!!success.isError, false);
    assert.deepEqual(success.content, [{type: "text", text: reply}]);

    const skipped = await call(4, {question: "Skip?"});
    skipped.end(JSON.stringify({error: "Skipped"}) + "\n");
    const skip = await receive(4);
    assert.equal(skip.isError, true);
    assert.equal(skip.content[0].text, "Skipped");

    const disconnected = await call(5, {question: "Disconnected?"});
    disconnected.end();
    const failure = await receive(5);
    assert.equal(failure.isError, true);
    assert.ok(failure.content[0].text.length > 0);
    assert.ok(!failure.content[0].text.includes(token));

    const cancelled = await call(6, {question: "Cancel?"});
    const closed = once(cancelled, "close");
    send({method: "notifications/cancelled", params: {requestId: 6, reason: "Stopped by client"}});
    await closed;
});
