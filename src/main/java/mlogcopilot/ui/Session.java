package mlogcopilot.ui;

import arc.Core;
import mlogcopilot.agent.*;
import mlogcopilot.mlog.*;
import mlogcopilot.util.TextUtil;
import java.util.Locale;

/** Owned exclusively by the scene thread. Rebuilding widgets never resets this state. */
final class Session{
    String prompt = "", base = "", code = "", undo, report = "", plan = "", output = "", log = "", status = "";
    String diagnostic = "", activeTool = "", model = "";
    AgentTask mode = AgentTask.GENERATE;
    AgentPhase phase;
    AgentHandle handle;
    int toolCount, epoch;
    long started, stopped;
    float progress;
    boolean notice, failed;

    static String tr(String key){
        return Core.bundle.get("mlogcopilot." + key, key);
    }

    static String plain(String text){
        return text.replace("[", "[[");
    }

    boolean running(){ return handle != null; }

    String elapsed(){
        long seconds = started == 0 ? 0 : Math.max(0, ((running() ? System.nanoTime() : stopped) - started) / 1_000_000_000L);
        return seconds / 60 + ":" + (seconds % 60 < 10 ? "0" : "") + seconds % 60;
    }

    String phaseName(){
        return phase == null ? tr("status.ready") : tr("phase." + phase.name().toLowerCase(Locale.ROOT));
    }

    String summary(){
        return (running() && !activeTool.isEmpty() && phase != AgentPhase.WAITING ? activeTool : phaseName()) +
            "   /   " + toolCount + " " + tr("calls") + "   /   " + elapsed();
    }

    void begin(){
        epoch++;
        started = System.nanoTime();
        stopped = 0;
        progress = .02f;
        phase = AgentPhase.COLLECT_CONTEXT;
        toolCount = 0;
        model = CopilotSettings.model();
        notice = true;
        failed = false;
        activeTool = log = plan = output = report = diagnostic = "";
        status = tr("status.started");
    }

    void event(AgentEvent event){
        progress = Math.max(progress, event.progress);
        if(event.phase == AgentPhase.OUTPUT){
            output = event.message;
            return;
        }
        if(event.phase == AgentPhase.PLAN){
            plan = event.message;
            return;
        }
        phase = event.phase;
        String line = phaseName();
        if(phase == AgentPhase.TOOL_CALL){
            if(event.toolResult.isEmpty()){
                activeTool = event.toolName;
                toolCount++;
            }else{
                activeTool = "";
                line = ("ok".equals(event.message) ? "+ " : "! ") + event.toolName + "   " +
                    TextUtil.limit(event.toolResult.replace('\n', ' '), 180);
            }
        }else if(phase == AgentPhase.GENERATE || phase == AgentPhase.REPAIR){
            line += "  " + event.message;
            output = "";
        }else if(phase == AgentPhase.WAITING){
            line += "  " + event.message;
        }
        log = TextUtil.limit(elapsed() + "    " + line + "\n" + log, 5500);
    }

    void finish(AgentResult result){
        if(!plan.isEmpty()) plan = tr("last-plan") + "   " + plan;
        handle = null;
        stopped = System.nanoTime();
        activeTool = output = "";
        progress = 1f;
        failed = !result.success && !result.cancelled;
        if(result.cancelled){
            phase = AgentPhase.CANCELLED;
            status = phaseName();
        }else if(result.validation != null){
            code = result.code;
            diagnostics(result.validation);
            status = tr(result.success ? "status.preview-ready" : "status.validation-failed");
        }else if(result.success){
            report = result.report;
            status = tr("report-ready");
        }else{
            status = result.error;
        }
    }

    void diagnostics(MlogValidationResult result){
        StringBuilder text = new StringBuilder(tr(result.hasErrors() ? "status.validation-failed" : "valid"));
        for(MlogDiagnostic issue : result.diagnostics) text.append('\n').append(issue);
        diagnostic = TextUtil.limit(text.toString(), 16000);
        failed = result.hasErrors();
    }
}
