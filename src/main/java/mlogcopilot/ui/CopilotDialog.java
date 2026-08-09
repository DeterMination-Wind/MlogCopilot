package mlogcopilot.ui;

import arc.Core;
import arc.scene.ui.Label;
import arc.scene.ui.TextArea;
import arc.scene.ui.layout.Table;
import arc.util.Align;
import mindustry.gen.Icon;
import mindustry.logic.LogicDialog;
import mindustry.ui.Styles;
import mindustry.ui.dialogs.BaseDialog;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mlogcopilot.agent.AgentEvent;
import mlogcopilot.agent.AgentEventListener;
import mlogcopilot.agent.AgentHandle;
import mlogcopilot.agent.AgentPhase;
import mlogcopilot.agent.AgentRequest;
import mlogcopilot.agent.AgentResult;
import mlogcopilot.agent.AgentRunner;
import mlogcopilot.agent.AgentTask;
import mlogcopilot.agent.ApplyResult;
import mlogcopilot.agent.ProcessorApplier;
import mlogcopilot.game.GameSnapshot;
import mlogcopilot.mlog.MlogDiagnostic;
import mlogcopilot.mlog.MlogValidationResult;
import mlogcopilot.mlog.MlogValidator;
import mlogcopilot.util.Hashing;
import mlogcopilot.util.TextUtil;

public final class CopilotDialog{
    private final AgentRunner runner = new AgentRunner();
    private final MlogValidator validator = new MlogValidator();
    private BaseDialog dialog;
    private Table panelRoot;
    private TextArea prompt;
    private TextArea code;
    private Label status;
    private Label timeline;
    private Label diff;
    private LogicBuild processor;
    private LogicDialog editor;
    private String baseCode = "";
    private String baseHash = "";
    private AgentResult result;
    private ApplyResult lastApply;
    private AgentHandle handle;
    private final StringBuilder timelineText = new StringBuilder();

    public void show(LogicBuild build){
        prepareTarget(build, null);
        showDialog();
    }

    public void showEditor(LogicDialog value){
        prepareTarget(null, value);
        showDialog();
    }

    /** Builds the compact surface shown on the right side of the native logic editor. */
    public Table createEditorPanel(LogicDialog value, Runnable close){
        prepareTarget(null, value);
        panelRoot = new Table(Styles.grayPanel);
        panelRoot.margin(8f);
        panelRoot.top().left();

        Table header = new Table();
        header.add("@mlogcopilot.editor-panel", Styles.outlineLabel).left().growX();
        header.button(Icon.cancel, Styles.cleari, () -> {
            cancelRequest();
            if(close != null) close.run();
        }).size(34f).tooltip("@mlogcopilot.hide-panel");
        panelRoot.add(header).growX().row();
        panelRoot.pane(Styles.smallPane, body -> buildBody(body, true)).grow().row();

        Table actions = new Table();
        buildActions(actions, true, close);
        panelRoot.add(actions).growX().row();
        return panelRoot;
    }

    public void cancelRequest(){
        if(handle != null && !handle.isCancelled()) handle.cancel();
    }

    private void prepareTarget(LogicBuild build, LogicDialog value){
        cancelRequest();
        processor = build;
        editor = value;
        baseCode = build != null && build.code != null ? build.code : value == null || value.canvas == null ? "" : value.canvas.save();
        baseHash = Hashing.sha256(baseCode);
        result = null;
        lastApply = null;
        timelineText.setLength(0);
    }

    private void showDialog(){
        if(dialog != null) dialog.hide();
        panelRoot = null;
        dialog = new BaseDialog("@mlogcopilot.title");
        dialog.cont.clearChildren();
        dialog.cont.center();

        Table frame = new Table(Styles.grayPanel);
        frame.margin(10f);
        frame.pane(Styles.smallPane, body -> buildBody(body, false)).grow();
        float width = Math.min(980f, Core.graphics.getWidth() * 0.88f);
        float height = Math.min(760f, Core.graphics.getHeight() * 0.78f);
        dialog.cont.add(frame).width(width).height(height).get();

        dialog.buttons.clearChildren();
        buildActions(dialog.buttons, false, this::hide);
        dialog.hidden(this::cancelRequest);
        dialog.addCloseListener();
        dialog.show();
    }

    private void buildBody(Table body, boolean compact){
        body.top().left();
        body.defaults().growX().left().pad(4f);

        body.add("@mlogcopilot.prompt", Styles.outlineLabel).left().row();
        prompt = new TextArea("");
        prompt.setPrefRows(compact ? 3f : 4f);
        body.add(prompt).height(compact ? 82f : 108f).growX().row();

        body.add("@mlogcopilot.preview", Styles.outlineLabel).left().row();
        code = new TextArea(baseCode);
        code.setPrefRows(compact ? 7f : 10f);
        body.add(code).height(compact ? 190f : 250f).growX().row();

        body.add("@mlogcopilot.status", Styles.outlineLabel).left().row();
        status = body.labelWrap(localized("mlogcopilot.status.ready", "Ready")).growX().get();
        status.setAlignment(Align.topLeft);
        body.row();

        body.add("@mlogcopilot.diagnostics", Styles.outlineLabel).left().row();
        diff = body.labelWrap("").growX().get();
        diff.setAlignment(Align.topLeft);
        body.row();

        body.add("@mlogcopilot.thinking", Styles.outlineLabel).left().row();
        timeline = body.labelWrap("").growX().get();
        timeline.setAlignment(Align.topLeft);
        body.row();
    }

    private void buildActions(Table actions, boolean compact, Runnable close){
        actions.defaults().growX();
        actions.button("@mlogcopilot.generate", Icon.play, Styles.logict, () -> start(AgentTask.GENERATE))
            .height(compact ? 42f : 48f).row();
        actions.button("@mlogcopilot.analyze", Icon.info, Styles.logict, () -> start(AgentTask.ANALYZE_BUG))
            .height(compact ? 42f : 48f).row();
        actions.button("@mlogcopilot.modify", Icon.edit, Styles.logict, () -> start(AgentTask.MODIFY_SELECTION))
            .height(compact ? 42f : 48f).row();

        Table commands = new Table();
        commands.button(Icon.ok, Styles.logici, this::apply).size(44f).tooltip("@mlogcopilot.apply");
        commands.button(Icon.refresh, Styles.logici, this::undo).size(44f).tooltip("@mlogcopilot.undo");
        commands.button(Icon.settings, Styles.logici, MlogCopilotSettings::open).size(44f).tooltip("@mlogcopilot.settings");
        if(compact){
            commands.button(Icon.cancel, Styles.logici, () -> {
                cancelRequest();
                if(close != null) close.run();
            }).size(44f).tooltip("@mlogcopilot.hide-panel");
        }else{
            commands.button(Icon.cancel, Styles.logici, this::hide).size(44f).tooltip("@mlogcopilot.cancel");
        }
        actions.add(commands).right().row();
    }

    private void start(AgentTask task){
        if(code == null || prompt == null || status == null || timeline == null) return;
        cancelRequest();
        final GameSnapshot snapshot = GameSnapshot.capture(processor);
        final AgentRequest request = AgentRequest.builder()
            .task(task)
            .prompt(prompt.getText())
            .currentCode(code.getText())
            .privileged(processor != null && processor.block != null && processor.block.privileged)
            .snapshot(snapshot)
            .provider(ProviderFactory.create())
            .endpoint(CopilotSettings.endpoint())
            .apiKey(CopilotSettings.apiKey())
            .model(CopilotSettings.model())
            .maxOutputTokens(CopilotSettings.maxOutputTokens())
            .temperature(CopilotSettings.temperature())
            .thinkingEnabled(CopilotSettings.thinkingEnabled())
            .reasoningEffort(CopilotSettings.reasoningEffort())
            .limits(CopilotSettings.limits())
            .build();
        timelineText.setLength(0);
        timeline.setText("");
        diff.setText("");
        status.setText(localized("mlogcopilot.status.started", "Request started"));
        handle = runner.start(request, this::onEvent, this::onComplete);
    }

    private void onEvent(AgentEvent event){
        Core.app.post(() -> {
            if(status == null || timeline == null || event == null) return;
            status.setText(localized("mlogcopilot.phase." + event.phase.name().toLowerCase(), event.phase.name()) + ": " + TextUtil.limit(event.message, 180));

            // Token deltas are already shown in the bounded code preview after completion.
            // Keeping them out of the timeline prevents one line per token from growing the UI.
            if(event.phase == AgentPhase.GENERATE) return;
            if(event.phase == AgentPhase.ANALYZE && event.toolName.length() == 0 && event.message.length() < 48) return;

            String line = event.toolName.length() > 0 ? event.toolName + ": " + event.toolResult : event.message;
            line = localized("mlogcopilot.phase." + event.phase.name().toLowerCase(), event.phase.name()) + ": " + TextUtil.limit(line, 1800);
            if(timelineText.length() > 0) timelineText.append('\n');
            timelineText.append(line);
            timeline.setText(TextUtil.limit(timelineText.toString(), 6000));
        });
    }

    private void onComplete(AgentResult value){
        Core.app.post(() -> {
            result = value;
            if(value == null || code == null || status == null || diff == null) return;
            code.setText(value.code);
            status.setText(value.success ? localized("mlogcopilot.status.preview-ready", "Preview ready") : TextUtil.limit(value.error, 500));
            diff.setText(TextUtil.limit(DiffUtil.unified(baseCode, value.code), 12000));
        });
    }

    private void apply(){
        String candidate = code == null ? "" : code.getText();
        boolean privileged = processor != null && processor.block != null && processor.block.privileged;
        MlogValidationResult validation = validator.validate(candidate, privileged);
        if(validation.hasErrors()){
            if(status != null) status.setText(localized("mlogcopilot.status.validation-failed", "Validation failed") + ": " + diagnostics(validation));
            return;
        }
        if(processor != null){
            lastApply = ProcessorApplier.apply(processor, baseHash, candidate);
            if(status != null) status.setText(lastApply.message);
            if(lastApply.isSuccess()){
                baseCode = candidate;
                baseHash = Hashing.sha256(candidate);
            }
        }else if(editor != null && editor.canvas != null){
            editor.canvas.load(candidate);
            baseCode = candidate;
            baseHash = Hashing.sha256(candidate);
            if(status != null) status.setText(localized("mlogcopilot.status.editor-applied", "Editor preview applied; close the original editor to commit"));
        }else if(status != null){
            status.setText(localized("mlogcopilot.status.no-target", "No writable processor is selected"));
        }
    }

    private void undo(){
        if(lastApply != null && lastApply.undo()){
            if(code != null) code.setText(baseCode);
            if(status != null) status.setText(localized("mlogcopilot.status.restored", "Previous configuration restored"));
        }else if(editor != null && editor.canvas != null){
            editor.canvas.load(baseCode);
            if(code != null) code.setText(baseCode);
            if(status != null) status.setText(localized("mlogcopilot.status.editor-restored", "Editor preview restored"));
        }else if(status != null){
            status.setText(localized("mlogcopilot.status.nothing-to-undo", "Nothing to undo"));
        }
    }

    private String diagnostics(MlogValidationResult value){
        StringBuilder result = new StringBuilder();
        for(MlogDiagnostic diagnostic : value.diagnostics) result.append(diagnostic).append(';');
        return TextUtil.limit(result.toString(), 1000);
    }

    private String localized(String key, String fallback){
        return Core.bundle == null ? fallback : Core.bundle.get(key, fallback);
    }

    private void hide(){
        cancelRequest();
        if(dialog != null) dialog.hide();
    }
}
