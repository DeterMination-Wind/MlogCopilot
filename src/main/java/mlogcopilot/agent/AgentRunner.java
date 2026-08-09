package mlogcopilot.agent;

import arc.util.serialization.JsonReader;
import arc.util.serialization.JsonValue;
import mlogcopilot.game.GameToolRegistry;
import mlogcopilot.game.ToolResult;
import mlogcopilot.llm.JsonSupport;
import mlogcopilot.llm.LlmEvent;
import mlogcopilot.llm.LlmEventListener;
import mlogcopilot.llm.LlmRequest;
import mlogcopilot.mlog.MlogKnowledgeBase;
import mlogcopilot.mlog.MlogValidator;
import mlogcopilot.mlog.MlogValidationResult;
import mlogcopilot.util.TextUtil;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

public final class AgentRunner{
    private final ExecutorService executor = Executors.newCachedThreadPool();
    private final MlogValidator validator;

    public AgentRunner(){
        validator = new MlogValidator();
    }

    public AgentHandle start(final AgentRequest request, final AgentEventListener listener){
        return start(request, listener, null);
    }

    public AgentHandle start(final AgentRequest request, final AgentEventListener listener, final AgentCompletionListener completion){
        final AtomicBoolean cancelled = new AtomicBoolean(false);
        final AgentHandle handle = new AgentHandle(cancelled);
        handle.future(executor.submit(() -> run(request, listener, completion, cancelled)));
        return handle;
    }

    public void shutdown(){
        executor.shutdownNow();
    }

    private void run(AgentRequest request, AgentEventListener listener, AgentCompletionListener completion, AtomicBoolean cancelled){
        String finalCode = request == null ? "" : request.currentCode;
        MlogValidationResult finalValidation = null;
        try{
            if(request == null) throw new IllegalArgumentException("Agent request is null");
            emit(listener, AgentEvent.phase(AgentPhase.COLLECT_CONTEXT, "Context snapshot ready", 0.05f));
            checkCancelled(cancelled);
            if(request.provider == null) throw new IllegalStateException("No LLM provider is configured");
            emit(listener, AgentEvent.phase(AgentPhase.ANALYZE, "Analyzing the request", 0.12f));

            String system = systemPrompt(request);
            String prompt = userPrompt(request);
            StringBuilder answer = new StringBuilder();
            int toolRounds = 0;
            boolean usedTool = false;
            while(true){
                checkCancelled(cancelled);
                if(toolRounds >= request.limits.maxToolRounds) throw new IllegalStateException("Tool-call limit reached (" + request.limits.maxToolRounds + ")");
                final List<ToolCall> calls = new ArrayList<ToolCall>();
                final StringBuilder roundText = new StringBuilder();
                final StringBuilder roundReasoning = new StringBuilder();
                emit(listener, AgentEvent.phase(AgentPhase.GENERATE, "Waiting for provider output", 0.18f + Math.min(0.28f, toolRounds * 0.002f)));
                LlmRequest llmRequest = LlmRequest.builder()
                    .endpoint(request.endpoint)
                    .apiKey(request.apiKey)
                    .model(request.model)
                    .systemPrompt(system)
                    .userPrompt(prompt)
                    .maxOutputTokens(request.maxOutputTokens)
                    .temperature(request.temperature)
                    .thinkingEnabled(request.thinkingEnabled)
                    .reasoningEffort(request.reasoningEffort)
                    .tools(request.tools.definitions())
                    .cancelled(cancelled)
                    .build();
                request.provider.stream(llmRequest, event -> {
                    if(event == null) return;
                    switch(event.type){
                        case TEXT_DELTA:
                            roundText.append(event.text);
                            emit(listener, AgentEvent.phase(AgentPhase.GENERATE, event.text, 0.25f));
                            break;
                        case REASONING_SUMMARY_DELTA:
                            roundReasoning.append(event.text);
                            emit(listener, AgentEvent.phase(AgentPhase.ANALYZE, event.text, 0.2f));
                            break;
                        case TOOL_CALL:
                            calls.add(new ToolCall(event.id, event.name, event.arguments));
                            break;
                        case ERROR:
                            throw new ProviderEventException(event.text);
                        default:
                            break;
                    }
                });
                if(roundText.length() > 0) answer.append(roundText);
                if(roundReasoning.length() > 0) emit(listener, AgentEvent.phase(AgentPhase.ANALYZE, TextUtil.limit(roundReasoning.toString(), 3000), 0.3f));

                if(calls.isEmpty()){
                    ToolCall fallback = parseFallbackTool(roundText.toString(), request.tools);
                    if(fallback != null) calls.add(fallback);
                }
                if(calls.isEmpty()) break;

                usedTool = true;
                toolRounds++;
                StringBuilder toolPrompt = new StringBuilder(prompt);
                for(ToolCall call : calls){
                    checkCancelled(cancelled);
                    emit(listener, new AgentEvent(AgentPhase.TOOL_CALL, "Calling " + call.name, 0.32f, call.name, ""));
                    JsonValue arguments;
                    try{ arguments = new JsonReader().parse(call.arguments == null || call.arguments.length() == 0 ? "{}" : call.arguments); }
                    catch(Throwable error){ arguments = JsonSupport.object(); }
                    ToolResult result = request.tools.execute(call.name, request.snapshot, arguments);
                    emit(listener, new AgentEvent(AgentPhase.TOOL_CALL, "Tool result: " + call.name, 0.34f, call.name, TextUtil.limit(result.text, 4000)));
                    toolPrompt.append("\n\nTOOL_RESULT ").append(call.name).append(":\n").append(result.text);
                }
                prompt = toolPrompt.toString();
                if(toolRounds >= request.limits.maxToolRounds && usedTool) throw new IllegalStateException("Tool-call limit reached (" + request.limits.maxToolRounds + ")");
            }

            String code = extractCode(answer.toString(), request.currentCode);
            MlogValidationResult validation = validate(code, request);
            finalCode = code;
            finalValidation = validation;
            int repairs = 0;
            while(validation.hasErrors() && repairs < request.limits.maxRepairAttempts){
                checkCancelled(cancelled);
                repairs++;
                emit(listener, AgentEvent.phase(AgentPhase.REPAIR, "Repair attempt " + repairs + "/" + request.limits.maxRepairAttempts, 0.45f + Math.min(0.4f, repairs * 0.006f)));
                String repairPrompt = prompt + "\n\nCANDIDATE_MLOG:\n" + code + "\n\nDIAGNOSTICS:\n" + diagnostics(validation) + "\nReturn only corrected Mlog in a fenced code block.";
                final StringBuilder repairText = new StringBuilder();
                LlmRequest repairRequest = LlmRequest.builder()
                    .endpoint(request.endpoint).apiKey(request.apiKey).model(request.model)
                    .systemPrompt(system).userPrompt(repairPrompt).maxOutputTokens(request.maxOutputTokens)
                    .temperature(request.temperature)
                    .thinkingEnabled(request.thinkingEnabled)
                    .reasoningEffort(request.reasoningEffort)
                    .cancelled(cancelled).build();
                request.provider.stream(repairRequest, event -> {
                    if(event.type == LlmEvent.Type.TEXT_DELTA) repairText.append(event.text);
                    if(event.type == LlmEvent.Type.ERROR) throw new ProviderEventException(event.text);
                });
                String repaired = extractCode(repairText.toString(), code);
                if(repaired.equals(code) && repairText.length() == 0) break;
                code = repaired;
                validation = validate(code, request);
            }

            finalCode = code;
            finalValidation = validation;

            emit(listener, AgentEvent.phase(AgentPhase.VALIDATE, validation.hasErrors() ? "Validation failed" : "Validation passed", 0.88f));
            if(validation.hasErrors()){
                emit(listener, AgentEvent.phase(AgentPhase.ERROR, "Generated code is not safe to apply", 1f));
                emit(listener, AgentEvent.phase(AgentPhase.DONE, "Request finished with diagnostics", 1f));
                complete(completion, AgentResult.failure("Generated code is not safe to apply", code, validation));
                return;
            }
            emit(listener, AgentEvent.phase(AgentPhase.PREVIEW, "Preview is ready for confirmation", 0.95f));
            emit(listener, AgentEvent.phase(AgentPhase.DONE, "Request finished; user confirmation is still required", 1f));
            complete(completion, AgentResult.success(code, validation));
        }catch(CancelledException error){
            emit(listener, AgentEvent.phase(AgentPhase.CANCELLED, "Request cancelled", 1f));
            complete(completion, AgentResult.cancelled());
        }catch(Throwable error){
            emit(listener, AgentEvent.phase(AgentPhase.ERROR, error.getMessage() == null ? "Agent request failed" : error.getMessage(), 1f));
            complete(completion, AgentResult.failure(error.getMessage(), finalCode, finalValidation));
        }
    }

    private void complete(AgentCompletionListener listener, AgentResult result){
        if(listener != null) listener.onComplete(result);
    }

    private MlogValidationResult validate(String code, AgentRequest request){
        java.util.Set<String> links = request.snapshot.focusedProcessor == null ? null : new java.util.HashSet<String>(request.snapshot.focusedProcessor.linkNames());
        return validator.validate(code, request.privileged, MlogKnowledgeBase.generate(), links);
    }

    private String systemPrompt(AgentRequest request){
        return "You are MlogCopilot for vanilla Mindustry v159.7. Never claim to have changed game state. " +
            "Use read-only tools when needed. Return Mlog only inside a fenced code block after analysis. " +
            "Do not invent links; preserve existing code unless the task asks for a replacement. Runtime reference:\n" +
            TextUtil.limit(JsonSupport.json(MlogKnowledgeBase.generate().toJson()), 24000);
    }

    private String userPrompt(AgentRequest request){
        StringBuilder result = new StringBuilder();
        result.append("TASK=").append(request.task).append("\nREQUEST:\n").append(request.prompt);
        if(request.currentCode.length() > 0) result.append("\nCURRENT_MLOG:\n").append(request.currentCode);
        if(request.snapshot.focusedProcessor != null) result.append("\nFOCUSED_PROCESSOR_HASH=").append(request.snapshot.focusedProcessor.codeHash);
        return result.toString();
    }

    private String extractCode(String value, String fallback){
        String text = TextUtil.stripCodeFence(value);
        try{
            JsonValue json = new JsonReader().parse(text);
            String code = JsonSupport.string(json, "code", JsonSupport.string(json, "replacement"));
            if(code.length() > 0) return code.trim();
        }catch(Throwable ignored){
        }
        return text.length() == 0 ? fallback : text;
    }

    private ToolCall parseFallbackTool(String text, GameToolRegistry tools){
        try{
            JsonValue json = new JsonReader().parse(TextUtil.stripCodeFence(text));
            String name = JsonSupport.string(json, "tool", JsonSupport.string(json, "name"));
            if(name.length() == 0 || tools.get(name) == null) return null;
            JsonValue args = JsonSupport.child(json, "arguments");
            return new ToolCall("fallback", name, args == null ? "{}" : JsonSupport.json(args));
        }catch(Throwable ignored){
            return null;
        }
    }

    private String diagnostics(MlogValidationResult result){
        StringBuilder value = new StringBuilder();
        for(mlogcopilot.mlog.MlogDiagnostic diagnostic : result.diagnostics) value.append(diagnostic).append('\n');
        return value.toString();
    }

    private void emit(AgentEventListener listener, AgentEvent event){
        if(listener != null) listener.onEvent(event);
    }

    private void checkCancelled(AtomicBoolean cancelled){
        if(cancelled.get() || Thread.currentThread().isInterrupted()) throw new CancelledException();
    }

    private static final class ToolCall{
        final String id;
        final String name;
        final String arguments;
        ToolCall(String id, String name, String arguments){ this.id = id; this.name = name; this.arguments = arguments; }
    }

    private static final class CancelledException extends RuntimeException{
    }

    private static final class ProviderEventException extends RuntimeException{
        ProviderEventException(String message){ super(message); }
    }
}
