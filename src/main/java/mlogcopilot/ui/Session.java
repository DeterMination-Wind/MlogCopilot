package mlogcopilot.ui;

import arc.Core;
import mlogcopilot.agent.*;
import mlogcopilot.mlog.*;
import mlogcopilot.util.TextUtil;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Owned exclusively by the scene thread. Rebuilding widgets never resets this state. */
final class Session{
    static final int MAX_ACTIVITIES = 60;

    static final class Activity{
        enum Kind{ TOOL, PHASE, COMPACT }
        enum Status{ RUNNING, OK, ERROR, INFO }

        final Kind kind;
        final String callId;
        final String time;
        final String title;
        final String args;
        String detail;
        Status status;
        boolean expanded;
        int revision;

        Activity(Kind kind, String callId, String time, String title, String args, String detail, Status status){
            this.kind = kind;
            this.callId = callId == null ? "" : callId;
            this.time = time == null ? "" : time;
            this.title = title == null ? "" : title;
            this.args = args == null ? "" : args;
            this.detail = detail == null ? "" : detail;
            this.status = status == null ? Status.INFO : status;
        }
    }

    final AgentSession agentSession = new AgentSession();
    final List<Activity> activities = new ArrayList<>();
    private final Map<String, String> runningTools = new LinkedHashMap<>();

    int index = 1;
    String firstPrompt = "";
    String prompt = "", lastFailedPrompt = "", base = "", code = "", sourceDraft = "", undo, report = "", plan = "", output = "", thinking = "", status = "";
    String diagnostic = "", activeTool = "", model = "", steerText = "";
    static final int MAX_THINKING_CHARS = 8000;
    int activityVersion;
    int thinkingVersion;
    int promptTokens, completionTokens, cachedTokens, contextWindow;
    boolean thinkingExpanded;
    AgentTask mode = AgentTask.GENERATE;
    AgentPhase phase;
    AgentHandle handle;
    int toolCount, epoch;
    long started, stopped;
    float progress;
    boolean notice, failed, requestFailed;

    static String tr(String key){
        return Core.bundle.get("mlogcopilot." + key, key);
    }

    static String plain(String text){
        return text == null ? "" : text.replace("[", "[[");
    }

    boolean running(){ return handle != null; }

    String elapsed(){
        long seconds = started == 0 ? 0 : Math.max(0, ((running() ? System.nanoTime() : stopped) - started) / 1_000_000_000L);
        return seconds / 60 + ":" + (seconds % 60 < 10 ? "0" : "") + seconds % 60;
    }

    String phaseName(){
        return phase == null ? tr("status.ready") : tr("phase." + phase.name().toLowerCase(Locale.ROOT));
    }

    String tokenSummary(){
        if(promptTokens <= 0) return "";
        StringBuilder sb = new StringBuilder();
        sb.append(formatK(promptTokens));
        if(contextWindow > 0){
            sb.append('/').append(formatK(contextWindow));
        }
        sb.append(" tok");
        if(cachedTokens > 0 && promptTokens > 0){
            int pct = Math.min(100, Math.round(cachedTokens * 100f / promptTokens));
            sb.append(" (").append(pct).append("% cache)");
        }
        return sb.toString();
    }

    private static String formatK(int tokens){
        if(tokens >= 1_000_000) return String.format(Locale.ROOT, "%.1fM", tokens / 1_000_000f);
        if(tokens >= 10_000) return (tokens / 1000) + "k";
        if(tokens >= 1000) return String.format(Locale.ROOT, "%.1fk", tokens / 1000f);
        return String.valueOf(tokens);
    }

    String summary(){
        String head = (running() && !activeTool.isEmpty() && phase != AgentPhase.WAITING ? activeTool : phaseName());
        String tok = tokenSummary();
        String baseSummary = head + "   /   " + toolCount + " " + tr("calls") + "   /   " + elapsed();
        return tok.isEmpty() ? baseSummary : baseSummary + "   /   " + tok;
    }

    String displayTitle(){
        String title = firstPrompt.isEmpty() ? prompt.trim() : firstPrompt;
        if(title.isEmpty()) title = tr("sessions.empty");
        return "#" + index + "  " + TextUtil.limit(title.replace('\n', ' '), 28);
    }

    void begin(){
        if(firstPrompt.isEmpty() && !prompt.trim().isEmpty()) firstPrompt = prompt.trim();
        epoch++;
        started = System.nanoTime();
        stopped = 0;
        progress = .02f;
        phase = AgentPhase.COLLECT_CONTEXT;
        toolCount = 0;
        model = CopilotSettings.model();
        notice = true;
        failed = false;
        requestFailed = false;
        activeTool = plan = output = thinking = report = diagnostic = "";
        runningTools.clear();
        activities.clear();
        activityVersion++;
        thinkingVersion++;
        status = tr("status.started");
    }

    void event(AgentEvent event){
        progress = Math.max(progress, event.progress);
        if(event.phase == AgentPhase.OUTPUT){
            output = event.message;
            return;
        }
        if(event.phase == AgentPhase.THINKING){
            String next = trimThinkingTail(event.message);
            if(!next.equals(thinking)){
                thinking = next;
                thinkingVersion++;
            }
            return;
        }
        if(event.phase == AgentPhase.USAGE){
            if(event.promptTokens > 0) promptTokens = event.promptTokens;
            if(event.completionTokens > 0) completionTokens = event.completionTokens;
            if(event.cachedTokens >= 0) cachedTokens = event.cachedTokens;
            if(event.contextWindow > 0) contextWindow = event.contextWindow;
            return;
        }
        if(event.phase == AgentPhase.PLAN){
            plan = event.message;
            return;
        }
        phase = event.phase;
        String now = elapsed();
        String line = phaseName();
        if(phase == AgentPhase.TOOL_CALL){
            if(event.toolResult.isEmpty()){
                String key = event.toolCallId.isEmpty() ? (event.toolName + "#" + toolCount) : event.toolCallId;
                runningTools.put(key, event.toolName);
                activeTool = event.toolName;
                toolCount++;
                prependActivity(new Activity(Activity.Kind.TOOL, event.toolCallId, now, event.toolName, event.message, "", Activity.Status.RUNNING));
            }else{
                removeRunningTool(event.toolCallId, event.toolName);
                boolean ok = "ok".equals(event.message);
                Activity.Status nextStatus = ok ? Activity.Status.OK : Activity.Status.ERROR;
                Activity pending = findPendingTool(event.toolCallId, event.toolName);
                if(pending != null){
                    pending.status = nextStatus;
                    pending.detail = event.toolResult;
                    pending.revision++;
                    activityVersion++;
                }else{
                    prependActivity(new Activity(Activity.Kind.TOOL, event.toolCallId, now, event.toolName, "", event.toolResult, nextStatus));
                }
            }
        }else if(phase == AgentPhase.COMPACT){
            String detail = event.message.isEmpty() ? line : event.message;
            prependActivity(new Activity(Activity.Kind.COMPACT, "", now, line, detail, "", Activity.Status.INFO));
        }else{
            if(phase == AgentPhase.GENERATE || phase == AgentPhase.REPAIR){
                line += "  " + event.message;
                output = "";
            }else if(phase == AgentPhase.WAITING || phase == AgentPhase.STEER){
                line += event.message.isEmpty() ? "" : "  " + event.message;
            }
            Activity.Status st = phase == AgentPhase.ERROR ? Activity.Status.ERROR : Activity.Status.INFO;
            prependActivity(new Activity(Activity.Kind.PHASE, "", now, line, "", "", st));
        }
    }

    private void removeRunningTool(String callId, String toolName){
        if(!callId.isEmpty() && runningTools.remove(callId) != null){
            refreshActiveTool();
            return;
        }
        String foundKey = null;
        for(Map.Entry<String, String> entry : runningTools.entrySet()){
            if(entry.getValue().equals(toolName)){
                foundKey = entry.getKey();
            }
        }
        if(foundKey != null) runningTools.remove(foundKey);
        refreshActiveTool();
    }

    private void refreshActiveTool(){
        String last = "";
        for(String name : runningTools.values()) last = name;
        activeTool = last;
    }

    private Activity findPendingTool(String callId, String toolName){
        if(!callId.isEmpty()){
            for(Activity item : activities){
                if(item.kind == Activity.Kind.TOOL && item.status == Activity.Status.RUNNING && callId.equals(item.callId)){
                    return item;
                }
            }
        }
        // Reverse-FIFO fallback for providers/tests without explicit callId.
        for(int i = activities.size() - 1; i >= 0; i--){
            Activity item = activities.get(i);
            if(item.kind == Activity.Kind.TOOL && item.status == Activity.Status.RUNNING && item.title.equals(toolName)){
                return item;
            }
        }
        return null;
    }

    private void prependActivity(Activity item){
        activities.add(0, item);
        while(activities.size() > MAX_ACTIVITIES){
            activities.remove(activities.size() - 1);
        }
        activityVersion++;
    }

    void finish(AgentResult result){
        if(!plan.isEmpty()) plan = tr("last-plan") + "   " + plan;
        handle = null;
        stopped = System.nanoTime();
        runningTools.clear();
        activeTool = "";
        progress = 1f;
        failed = !result.success && !result.cancelled;
        requestFailed = !result.success && !result.cancelled && result.validation == null;
        if(requestFailed){
            lastFailedPrompt = prompt;
        }else if(result.success){
            lastFailedPrompt = "";
        }
        if(result.cancelled){
            phase = AgentPhase.CANCELLED;
            status = phaseName();
            if(result.code != null && !result.code.trim().isEmpty() && !result.code.equals(code)){
                code = result.code;
                sourceDraft = result.code;
            }
        }else if(result.validation != null){
            output = "";
            code = result.code;
            sourceDraft = result.code;
            diagnostics(result.validation);
            status = tr(result.success ? "status.preview-ready" : "status.validation-failed");
        }else if(result.success){
            output = "";
            report = result.report;
            status = tr("report-ready");
        }else{
            // Keep partial output and any draft edits made before failure so the user can follow up or retry.
            if(result.code != null && !result.code.trim().isEmpty() && !result.code.equals(code)){
                code = result.code;
                sourceDraft = result.code;
            }
            status = result.error;
        }
        activityVersion++;
    }

    void diagnostics(MlogValidationResult result){
        StringBuilder text = new StringBuilder(tr(result.hasErrors() ? "status.validation-failed" : "valid"));
        for(MlogDiagnostic issue : result.diagnostics) text.append('\n').append(issue);
        diagnostic = TextUtil.limit(text.toString(), 16000);
        failed = result.hasErrors();
    }

    static String trimThinkingTail(String raw){
        if(raw == null || raw.isEmpty()) return "";
        if(raw.length() <= MAX_THINKING_CHARS) return raw;
        int start = raw.length() - MAX_THINKING_CHARS;
        int nl = raw.indexOf('\n', start);
        if(nl > start && nl - start < 120) start = nl + 1;
        String tail = raw.substring(start);
        return tail.startsWith("...\n") ? tail : "...\n" + tail;
    }
}
