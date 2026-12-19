package mlogcopilot.agent;

import arc.util.serialization.JsonValue;
import mlogcopilot.game.*;
import mlogcopilot.llm.JsonSupport;
import java.util.function.Consumer;
import java.util.function.Function;

/** Per-run tools. No mutable session state is installed on a shared registry. */
final class WorkflowTools{
    static GameToolRegistry create(GameToolRegistry base, Consumer<PlayerQuestion> ask, Consumer<String> plan){
        GameToolRegistry tools = new GameToolRegistry();
        tools.registerAll(base.all());
        if(ask != null){
            tools.register(new Tool("ask_user",
                "Ask the player one essential question via the in-game HUD. Optional choices, free text always allowed. Never request secrets or permission to apply code. Respect a skip.",
                "{\"type\":\"object\",\"properties\":{\"question\":{\"type\":\"string\",\"maxLength\":400},\"options\":{\"type\":\"array\",\"maxItems\":5,\"items\":{\"type\":\"string\",\"maxLength\":80}}},\"required\":[\"question\"]}",
                args -> {
                    PlayerQuestion question = new PlayerQuestion(args, false);
                    ask.accept(question);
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
                plan.accept(lines.toString());
                JsonValue result = JsonSupport.object();
                JsonSupport.put(result, "completed", done);
                return ToolResult.ok(result);
            }));
        return tools;
    }

    private static final class Tool implements GameTool{
        private final String name, description, schema;
        private final Function<JsonValue, ToolResult> execute;
        Tool(String name, String description, String schema, Function<JsonValue, ToolResult> execute){
            this.name = name;
            this.description = description;
            this.schema = schema;
            this.execute = execute;
        }
        public String name(){ return name; }
        public String description(){ return description; }
        public JsonValue schema(){ return JsonSupport.parse(schema); }
        public ToolResult execute(GameSnapshot snapshot, JsonValue args){ return execute.apply(args); }
    }
}
