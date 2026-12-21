package mlogcopilot.agent;

import arc.func.Cons;
import arc.func.Func;
import arc.util.serialization.JsonValue;
import mlogcopilot.game.*;
import mlogcopilot.knowledge.KnowledgeRepository;
import mlogcopilot.llm.JsonSupport;
import mlogcopilot.mlog.MlogDiagnostic;
import mlogcopilot.mlog.MlogValidationResult;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Per-run tools. No mutable session state is installed on a shared registry. */
final class WorkflowTools{
    static GameToolRegistry create(GameToolRegistry base, Cons<PlayerQuestion> ask, Cons<String> plan,
                                   KnowledgeRepository knowledge, Set<String> enabledPacks, boolean privileged,
                                   DraftBuffer draftBuffer){
        GameToolRegistry tools = new GameToolRegistry();
        tools.registerAll(base.all());
        if(ask != null){
            tools.register(new Tool("ask_user",
                "Ask the player one essential question via the in-game HUD. Optional choices, free text always allowed. Never request secrets or permission to apply code. Respect a skip.",
                "{\"type\":\"object\",\"properties\":{\"question\":{\"type\":\"string\",\"maxLength\":400},\"options\":{\"type\":\"array\",\"maxItems\":5,\"items\":{\"type\":\"string\",\"maxLength\":80}}},\"required\":[\"question\"]}",
                args -> {
                    PlayerQuestion question = new PlayerQuestion(args, false);
                    ask.get(question);
                    try{
                        return question.await(300_000L);
                    }catch(InterruptedException error){
                        Thread.currentThread().interrupt();
                        return ToolResult.error("Cancelled");
                    }
                }));
        }
        tools.register(new Tool("update_plan",
            "Publish a short user-facing checklist, with the number of completed steps. Repeat on progress. Keep the same step order.",
            "{\"type\":\"object\",\"properties\":{\"steps\":{\"type\":\"array\",\"minItems\":1,\"maxItems\":8,\"items\":{\"type\":\"string\",\"maxLength\":100}},\"completed\":{\"type\":\"integer\",\"minimum\":0}},\"required\":[\"steps\",\"completed\"]}",
            args -> {
                JsonValue steps = args.get("steps");
                JsonValue number = args.get("completed");
                if(steps == null || !steps.isArray() || steps.size < 1 || steps.size > 8 || number == null || !number.isNumber()
                    || number.asDouble() != number.asInt() || number.asInt() < 0 || number.asInt() > steps.size)
                    return ToolResult.error("Expected 1-8 steps and a valid completed count");
                int done = number.asInt();
                StringBuilder lines = new StringBuilder(done + "/" + steps.size);
                int i = 0;
                for(JsonValue step : steps){
                    if(!step.isString() || step.asString().trim().isEmpty() || step.asString().length() > 100)
                        return ToolResult.error("Steps must be short non-empty strings");
                    lines.append('\n').append(i < done ? "+ " : i == done ? "> " : "- ").append(step.asString().replace('\n',' '));
                    i++;
                }
                plan.get(lines.toString());
                JsonValue result = JsonSupport.object();
                JsonSupport.put(result, "completed", done);
                return ToolResult.ok(result);
            }));

        if(knowledge != null && enabledPacks != null && !enabledPacks.isEmpty()){
            tools.register(new Tool("search_knowledge",
                "Search enabled Mlog/LogicSugar/Mindcode knowledge packs by keyword. Returns ranked pack/entry handles and snippets.",
                "{\"type\":\"object\",\"properties\":{\"query\":{\"type\":\"string\",\"maxLength\":200},\"pack\":{\"type\":\"string\",\"maxLength\":64},\"offset\":{\"type\":\"integer\",\"minimum\":0}},\"required\":[\"query\"]}",
                args -> {
                    String query = JsonSupport.string(args, "query", "").trim();
                    if(query.isEmpty()) return ToolResult.error("Missing non-empty query");
                    String pack = JsonSupport.string(args, "pack", "");
                    int offset = intArg(args, "offset", 0);
                    Map<String, Object> result = knowledge.search(enabledPacks, privileged, query, pack, offset);
                    return ToolResult.ok(toJson(result));
                }));
            tools.register(new Tool("read_knowledge_entry",
                "Read a specific knowledge entry by pack and entry id (paginated in 4000-char chunks via offset).",
                "{\"type\":\"object\",\"properties\":{\"pack\":{\"type\":\"string\",\"maxLength\":64},\"entry\":{\"type\":\"string\",\"maxLength\":80},\"offset\":{\"type\":\"integer\",\"minimum\":0}},\"required\":[\"pack\",\"entry\"]}",
                args -> {
                    String pack = JsonSupport.string(args, "pack", "").trim();
                    String entry = JsonSupport.string(args, "entry", "").trim();
                    int offset = intArg(args, "offset", 0);
                    Map<String, Object> result = knowledge.readEntry(enabledPacks, privileged, pack, entry, offset);
                    if(result.containsKey("error")) return ToolResult.error(String.valueOf(result.get("error")));
                    return ToolResult.ok(toJson(result));
                }));
        }

        if(draftBuffer != null){
            registerDraftTools(tools, draftBuffer, privileged);
        }
        return tools;
    }

    private static void registerDraftTools(GameToolRegistry tools, DraftBuffer draft, boolean privileged){
        tools.register(new ContextTool("get_draft",
            "Read the current working code draft (line-numbered, paginated) with revision and hash.",
            "{\"type\":\"object\",\"properties\":{\"startLine\":{\"type\":\"integer\",\"minimum\":1},\"maxLines\":{\"type\":\"integer\",\"minimum\":1,\"maximum\":200}}}",
            (snapshot, args) -> {
                String[] lines = draft.lines();
                int startLine = Math.max(1, intArg(args, "startLine", 1));
                int maxLines = Math.max(1, Math.min(200, intArg(args, "maxLines", 120)));
                int from = Math.min(lines.length, startLine - 1);
                int to = Math.min(lines.length, from + maxLines);
                StringBuilder numbered = new StringBuilder();
                for(int i = from; i < to; i++){
                    if(i > from) numbered.append('\n');
                    numbered.append(i + 1).append(": ").append(lines[i]);
                }
                JsonValue out = JsonSupport.object();
                JsonSupport.put(out, "revision", draft.revision());
                JsonSupport.put(out, "hash", draft.hash());
                JsonSupport.put(out, "totalLines", lines.length);
                JsonSupport.put(out, "startLine", startLine);
                JsonSupport.put(out, "returnedLines", to - from);
                JsonSupport.put(out, "hasMore", to < lines.length);
                JsonSupport.put(out, "code", numbered.toString());
                return ToolResult.ok(out);
            }));

        tools.register(new ContextTool("set_draft",
            "Replace the entire working code draft and immediately validate it in-game. Returns revision, hash, and diagnostics.",
            "{\"type\":\"object\",\"properties\":{\"code\":{\"type\":\"string\",\"maxLength\":60000}},\"required\":[\"code\"]}",
            (snapshot, args) -> {
                String code = JsonSupport.string(args, "code", "");
                if(code.trim().isEmpty()) return ToolResult.error("Missing non-empty code");
                MlogValidationResult validation = draft.set(code, privileged, snapshotLinks(snapshot));
                return ToolResult.ok(draftValidationJson(draft, validation));
            }));

        tools.register(new ContextTool("edit_draft",
            "Surgically replace lines [startLine..endLine] (1-based inclusive; use endLine = startLine - 1 to insert) in the working draft and immediately validate it.",
            "{\"type\":\"object\",\"properties\":{\"startLine\":{\"type\":\"integer\",\"minimum\":1},\"endLine\":{\"type\":\"integer\",\"minimum\":0},\"replacement\":{\"type\":\"string\",\"maxLength\":30000},\"baseHash\":{\"type\":\"string\",\"maxLength\":80}},\"required\":[\"startLine\",\"endLine\",\"replacement\"]}",
            (snapshot, args) -> {
                JsonValue start = JsonSupport.child(args, "startLine");
                JsonValue end = JsonSupport.child(args, "endLine");
                if(start == null || !start.isNumber() || end == null || !end.isNumber()){
                    return ToolResult.error("startLine and endLine must be integers");
                }
                String replacement = JsonSupport.string(args, "replacement", "");
                String baseHash = JsonSupport.string(args, "baseHash", "");
                try{
                    MlogValidationResult validation = draft.applyPatch(
                        start.asInt(), end.asInt(), replacement, baseHash, privileged, snapshotLinks(snapshot));
                    return ToolResult.ok(draftValidationJson(draft, validation));
                }catch(RuntimeException error){
                    return ToolResult.error(error.getMessage());
                }
            }));

        tools.register(new ContextTool("validate_draft",
            "Validate the current working code draft against the focused processor's links and instruction budget.",
            "{\"type\":\"object\",\"properties\":{}}",
            (snapshot, args) -> {
                MlogValidationResult validation = draft.validate(privileged, snapshotLinks(snapshot));
                return ToolResult.ok(draftValidationJson(draft, validation));
            }));
    }

    private static Set<String> snapshotLinks(GameSnapshot snapshot){
        if(snapshot == null || snapshot.focusedProcessor == null) return null;
        return new HashSet<>(snapshot.focusedProcessor.linkNames());
    }

    private static JsonValue draftValidationJson(DraftBuffer draft, MlogValidationResult validation){
        JsonValue out = JsonSupport.object();
        JsonSupport.put(out, "revision", draft.revision());
        JsonSupport.put(out, "hash", draft.hash());
        JsonSupport.put(out, "lineCount", draft.lineCount());
        JsonSupport.put(out, "valid", !validation.hasErrors());
        JsonSupport.put(out, "instructionCount", validation.instructionCount);
        JsonSupport.put(out, "maxInstructions", mindustry.logic.LExecutor.maxInstructions);
        JsonValue diagnostics = JsonSupport.array();
        int maxDiag = 40;
        int totalDiag = validation.diagnostics.size();
        for(int i = 0; i < totalDiag && i < maxDiag; i++){
            MlogDiagnostic d = validation.diagnostics.get(i);
            JsonValue item = JsonSupport.object();
            JsonSupport.put(item, "severity", d.severity.name());
            JsonSupport.put(item, "line", d.line);
            JsonSupport.put(item, "message", d.message);
            diagnostics.addChild(item);
            diagnostics.size++;
        }
        JsonSupport.put(out, "diagnostics", diagnostics);
        if(totalDiag > maxDiag){
            JsonSupport.put(out, "truncatedCount", totalDiag - maxDiag);
        }
        return out;
    }

    private static int intArg(JsonValue args, String name, int fallback){
        JsonValue child = JsonSupport.child(args, name);
        return child != null && child.isNumber() ? child.asInt() : fallback;
    }

    @SuppressWarnings("unchecked")
    private static JsonValue toJson(Object value){
        if(value == null) return new JsonValue(JsonValue.ValueType.nullValue);
        if(value instanceof JsonValue) return (JsonValue)value;
        if(value instanceof String) return new JsonValue((String)value);
        if(value instanceof Boolean) return new JsonValue(((Boolean)value).booleanValue());
        if(value instanceof Integer || value instanceof Long) return new JsonValue(((Number)value).longValue());
        if(value instanceof Number) return new JsonValue(((Number)value).doubleValue());
        if(value instanceof Map){
            JsonValue obj = JsonSupport.object();
            for(Map.Entry<?, ?> entry : ((Map<?, ?>)value).entrySet()){
                JsonSupport.put(obj, String.valueOf(entry.getKey()), toJson(entry.getValue()));
            }
            return obj;
        }
        if(value instanceof List){
            JsonValue arr = JsonSupport.array();
            for(Object item : (List<?>)value){
                arr.addChild(toJson(item));
                arr.size++;
            }
            return arr;
        }
        return new JsonValue(String.valueOf(value));
    }

    private static final class Tool implements GameTool{
        private final String name, description, schema;
        private final Func<JsonValue, ToolResult> execute;
        Tool(String name, String description, String schema, Func<JsonValue, ToolResult> execute){
            this.name = name;
            this.description = description;
            this.schema = schema;
            this.execute = execute;
        }
        public String name(){ return name; }
        public String description(){ return description; }
        public JsonValue schema(){ return JsonSupport.parse(schema); }
        public ToolResult execute(GameSnapshot snapshot, JsonValue args){ return execute.get(args); }
    }

    private interface BiFunc<A, B, R>{
        R get(A a, B b);
    }

    private static final class ContextTool implements GameTool{
        private final String name, description, schema;
        private final BiFunc<GameSnapshot, JsonValue, ToolResult> execute;
        ContextTool(String name, String description, String schema, BiFunc<GameSnapshot, JsonValue, ToolResult> execute){
            this.name = name;
            this.description = description;
            this.schema = schema;
            this.execute = execute;
        }
        public String name(){ return name; }
        public String description(){ return description; }
        public JsonValue schema(){ return JsonSupport.parse(schema); }
        public ToolResult execute(GameSnapshot snapshot, JsonValue args){ return execute.get(snapshot, args); }
    }
}
