package mlogcopilot.ui;

import arc.ApplicationListener;
import arc.Core;
import arc.Events;
import arc.graphics.Color;
import arc.scene.ui.TextField;
import arc.util.Align;
import arc.util.Log;
import mindustry.Vars;
import mindustry.game.EventType.*;
import mindustry.logic.LExecutor;
import mindustry.logic.LogicDialog;
import mindustry.gen.Icon;
import mindustry.graphics.Pal;
import mindustry.ui.Styles;
import mindustry.ui.dialogs.BaseDialog;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mlogcopilot.agent.*;
import mlogcopilot.game.GameSnapshot;
import mlogcopilot.game.ProcessorSnapshot;
import mlogcopilot.mcp.AskUserBridge;
import mlogcopilot.mlog.*;
import mlogcopilot.util.Hashing;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.HashSet;
import java.util.Map;
import static mlogcopilot.ui.Session.*;

/** Owns the target and workflow, independently of both the workbench and HUD. */
public final class CopilotDialog{
    final AgentRunner runner = new AgentRunner();
    private final Workbench view = new Workbench(this);
    private final CopilotHud hud = new CopilotHud(this);
    private final Map<Integer, List<Session>> sessionsByPos = new HashMap<>();
    private final Map<Integer, Session> activeSessionByPos = new HashMap<>();
    private int nextSessionIndex = 1;
    Session state = new Session();
    private LogicBuild processor;
    private LogicDialog editor;
    private boolean detached, privileged;
    private AskUserBridge bridge;
    private String lastValidatedSource = "";
    private String lastValidatedCompiled = "";
    PlayerQuestion question;

    public CopilotDialog(){
        MlogValidator.registerMainThread();
        Events.run(Trigger.update, hud::update);
        Events.on(ResetEvent.class, e -> reset());
        Events.on(WorldLoadBeginEvent.class, e -> reset());
        Events.on(DisposeEvent.class, e -> {
            autoSaveAllDirty();
            CopilotSettings.flush();
            cancelRequest();
            closeMcp();
            runner.shutdown();
        });
        if(Core.app != null){
            Core.app.addListener(new ApplicationListener(){
                @Override public void pause(){
                    autoSaveAllDirty();
                    CopilotSettings.flush();
                }
            });
        }
    }

    private void reset(){
        autoSaveAllDirty();
        cancelRequest();
        closeMcp();
        if(view.isShown()) view.hide();
        processor = null;
        editor = null;
        detached = privileged = false;
        sessionsByPos.clear();
        activeSessionByPos.clear();
        nextSessionIndex = 1;
        state = createFreshSession("");
    }

    public void show(LogicBuild build){ select(build, null); }

    public void showEditor(LogicDialog value){
        LExecutor executor = (LExecutor)field(value, "executor");
        select(executor == null ? null : executor.build, value);
    }

    private static Object field(LogicDialog value, String name){
        if(value == null) return null;
        Object result = readField(LogicDialog.class, value, name);
        if(result == null && value.getClass() != LogicDialog.class){
            result = readField(value.getClass(), value, name);
        }
        return result;
    }

    private static Object readField(Class<?> owner, LogicDialog value, String name){
        try{
            Field field = owner.getDeclaredField(name);
            field.setAccessible(true);
            return field.get(value);
        }catch(ReflectiveOperationException | RuntimeException ignored){ return null; }
    }

    static boolean isSugarEditor(LogicDialog logic){
        return LogicEditorBridge.isLogicSugar(logic) || (logic != null && logic.getClass().getName().indexOf("Sugar") >= 0);
    }

    static boolean isSugarCodeMode(LogicDialog logic){
        if(logic == null) return false;
        try{
            Method method = logic.getClass().getMethod("getEditorMode");
            Object mode = method.invoke(logic);
            return mode != null && "CODE".equals(mode.toString());
        }catch(ReflectiveOperationException | RuntimeException ignored){
            return false;
        }
    }

    private static void dismissSugarMobileIme(){
        try{
            Class<?> bridgeClass = Class.forName("logicsugar.assist.ts.ui.MobileImeBridge");
            Object instance = bridgeClass.getMethod("get").invoke(null);
            if(instance != null){
                bridgeClass.getMethod("dismissKeyboard").invoke(instance);
            }
        }catch(ReflectiveOperationException | LinkageError | RuntimeException ignored){
        }
    }

    private void select(LogicBuild build, LogicDialog logic){
        boolean sameProcessor = build != null && processor == build;
        boolean sameEditor = build == null && processor == null && editor == logic && !detached;
        if(sameProcessor || sameEditor){
            editor = logic;
            detached = false;
            privileged = logic != null ? Boolean.TRUE.equals(field(logic, "privileged")) :
                build != null && build.block != null && build.block.privileged;
            String latest = readTarget();
            if(state.running() || !state.base.equals(state.code) || state.base.equals(latest)){
                reopen();
                return;
            }
            // Same processor whose code changed externally while no draft edits exist:
            // refresh base/code in place without wiping prompt, report, or session history.
            state.base = state.code = latest;
            state.undo = null;
            state.diagnostic = "";
            reopen();
            return;
        }
        if(state.running()){
            confirm(tr("switch"), () -> load(build, logic));
        }else{
            load(build, logic);
        }
    }

    private int targetKey = -1;

    private int currentTargetKey(){
        return targetKey;
    }

    private void syncTargetIfClean(){
        String latest = readTarget();
        if(state.base.equals(state.code) && !state.base.equals(latest)){
            state.base = state.code = latest;
            state.undo = null;
            state.diagnostic = "";
        }
    }

    private List<Session> sessionsForKey(int key){
        List<Session> list = sessionsByPos.get(Integer.valueOf(key));
        if(list == null){
            list = new ArrayList<>();
            sessionsByPos.put(Integer.valueOf(key), list);
        }
        return list;
    }

    List<Session> currentSessions(){
        int key = currentTargetKey();
        List<Session> list = sessionsForKey(key);
        if(!list.contains(state)){
            list.add(state);
        }
        activeSessionByPos.put(Integer.valueOf(key), state);
        return list;
    }

    private Session createFreshSession(String initialCode){
        Session s = new Session();
        s.index = nextSessionIndex++;
        s.code = s.base = initialCode == null ? "" : initialCode;
        s.mode = s.code.trim().isEmpty() ? AgentTask.GENERATE : AgentTask.MODIFY_SELECTION;
        return s;
    }

    private void load(LogicBuild build, LogicDialog logic){
        if(state.running()) cancelRequest();
        // Save outgoing target session so switching back preserves its conversation & draft.
        int prevKey = currentTargetKey();
        List<Session> prevList = sessionsForKey(prevKey);
        if(!prevList.contains(state)) prevList.add(state);
        activeSessionByPos.put(Integer.valueOf(prevKey), state);

        processor = build;
        editor = logic;
        detached = false;
        privileged = logic != null ? Boolean.TRUE.equals(field(logic, "privileged")) :
            build != null && build.block != null && build.block.privileged;

        targetKey = (build != null && build.isValid()) ? build.pos() : -1;
        int nextKey = targetKey;
        Session restored = activeSessionByPos.get(Integer.valueOf(nextKey));
        if(restored != null){
            state = restored;
            syncTargetIfClean();
        }else{
            state = createFreshSession(readTarget());
            sessionsForKey(nextKey).add(state);
            activeSessionByPos.put(Integer.valueOf(nextKey), state);
        }
        view.tab = 0;
        reopen();
    }

    void editorClosed(LogicDialog value){
        if(editor != value) return;
        editor = null;
        // A reused LogicDialog may already refer to another target. Never write to it after dismissal.
        detached = processor == null || !processor.isValid();
    }

    String target(){
        if(detached) return tr("detached");
        if(processor != null && processor.isValid() && processor.block != null){
            return processor.block.localizedName + "  " + processor.tileX() + ", " + processor.tileY();
        }
        return tr(editor == null ? "scratch" : "editor");
    }

    private String readTarget(){
        if(editor != null && editor.isShown()){
            String saved = editor.canvas.save();
            if(saved != null) return saved;
        }
        return processor == null || processor.code == null ? "" : processor.code;
    }

    boolean writable(){
        return !detached && (editor != null && editor.isShown() || processor != null && processor.isValid());
    }

    void reopen(){
        dismissSugarMobileIme();
        view.rebuild();
        if(!view.isShown()) view.show();
        if(!state.running()) state.notice = false;
    }

    boolean visible(){ return view.isShown(); }

    void start(){
        Session s = state;
        if(s.running()) return;
        String problem = CopilotSettings.configurationError();
        if(!problem.isEmpty()){
            error(problem);
            MlogCopilotSettings.open();
            return;
        }
        if(s.prompt.trim().isEmpty() && s.mode != AgentTask.ANALYZE_BUG){
            error(tr("need-prompt"));
            return;
        }
        try{
            s.begin();
            int epoch = s.epoch;
            LogicBuild focus = processor != null && processor.isValid() ? processor : null;
            String ep = CopilotSettings.endpoint();
            AgentRequest request = AgentRequest.builder()
                .task(s.mode).prompt(s.prompt).currentCode(s.code).privileged(privileged)
                .snapshot(GameSnapshot.capture(focus)).provider(ProviderFactory.create())
                .endpoint(ep).apiKey(CopilotSettings.apiKey()).model(s.model)
                .maxOutputTokens(CopilotSettings.maxOutputTokens())
                .contextWindowTokens(CopilotSettings.detectedContextWindow(ep, s.model))
                .temperature(CopilotSettings.temperature())
                .thinkingEnabled(CopilotSettings.thinkingEnabled()).reasoningEffort(CopilotSettings.reasoningEffort())
                .streaming(CopilotSettings.streaming()).limits(CopilotSettings.limits())
                .enabledKnowledgePacks(CopilotSettings.enabledKnowledgePacks(SugarBridge.isAvailable()))
                .preferLogicSugar(SugarBridge.isAvailable())
                .session(s.agentSession)
                .askPlayer(q -> Core.app.post(() -> {
                    if(current(s, epoch)) offer(q);
                    else q.dismiss("Session closed");
                })).build();
            s.handle = runner.start(request, event -> Core.app.post(() -> {
                if(current(s, epoch)) s.event(event);
            }), result -> Core.app.post(() -> {
                if(!current(s, epoch)) return;
                s.finish(result);
                autoSaveSession(s);
                s.notice = !visible();
                view.select(result.validation == null ? 0 : result.success ? 2 : 3);
            }));
            view.select(0);
        }catch(RuntimeException ex){
            s.phase = AgentPhase.ERROR;
            s.stopped = System.nanoTime();
            s.requestFailed = true;
            s.lastFailedPrompt = s.prompt;
            error(ex.getMessage());
        }
    }

    void retryLast(){
        Session s = state;
        if(s.running()) return;
        if(s.lastFailedPrompt != null && !s.lastFailedPrompt.trim().isEmpty()){
            s.prompt = s.lastFailedPrompt;
            if(visible()) view.rebuild();
        }
        start();
    }

    boolean steer(String instruction){
        Session s = state;
        if(!s.running() || instruction == null || instruction.trim().isEmpty()) return false;
        if(s.handle.steer(instruction.trim())){
            s.steerText = "";
            return true;
        }
        return false;
    }

    void createNewSession(){
        if(state.running()) return;
        int key = currentTargetKey();
        List<Session> list = sessionsForKey(key);
        if(!list.contains(state)) list.add(state);
        Session fresh = createFreshSession(readTarget());
        list.add(0, fresh);
        state = fresh;
        activeSessionByPos.put(Integer.valueOf(key), state);
        view.tab = 0;
        if(visible()) view.rebuild();
    }

    void switchSession(Session target){
        if(state.running() || target == null || target == state) return;
        int key = currentTargetKey();
        state = target;
        activeSessionByPos.put(Integer.valueOf(key), state);
        syncTargetIfClean();
        if(visible()) view.rebuild();
    }

    void deleteSession(Session target){
        if(state.running() || target == null) return;
        int key = currentTargetKey();
        List<Session> list = sessionsForKey(key);
        if(list.size() <= 1){
            resetSession();
            return;
        }
        list.remove(target);
        if(state == target){
            state = list.get(0);
            activeSessionByPos.put(Integer.valueOf(key), state);
            syncTargetIfClean();
            view.tab = 0;
        }
        if(visible()) view.rebuild();
    }

    void openSessionPicker(){
        if(state.running()) return;
        BaseDialog modal = new BaseDialog("@mlogcopilot.sessions.title");
        modal.cont.pane(Styles.smallPane, list -> {
            list.top().left();
            list.defaults().growX().minWidth(0f).padBottom(6f);
            list.button(tr("sessions.new"), Icon.add, Styles.logict, () -> {
                modal.hide();
                createNewSession();
            }).height(46f).row();
            for(Session item : new ArrayList<>(currentSessions())){
                boolean active = item == state;
                list.table(row -> {
                    String meta = tr("sessions.turns").replace("{0}", String.valueOf(item.agentSession.turnCount()));
                    String tok = item.tokenSummary();
                    if(!tok.isEmpty()) meta += " · " + tok;
                    String label = plain(item.displayTitle()) + "\n[gray]" + plain(meta) + "[]";
                    arc.scene.ui.TextButton btn = row.button(label, Styles.flatTogglet, () -> {
                        modal.hide();
                        switchSession(item);
                    }).checked(active).growX().minWidth(0f).minHeight(54f).left().get();
                    btn.getLabel().setAlignment(arc.util.Align.left);
                    btn.getLabel().setWrap(true);
                    btn.getLabelCell().growX().minWidth(0f).left();
                    row.button(Icon.trash, Styles.cleari, () -> {
                        modal.hide();
                        confirm(tr("sessions.delete-confirm"), () -> deleteSession(item));
                    }).size(44f).padLeft(4f);
                }).growX().minWidth(0f).row();
            }
        }).grow().minSize(0f).maxWidth(480f).maxHeight(520f).get().setScrollingDisabled(true, false);
        modal.buttons.button("@back", Styles.grayt, modal::hide).growX().maxWidth(180f).height(46f);
        modal.addCloseListener();
        modal.show();
    }

    void resetSession(){
        Session s = state;
        if(s.running()) return;
        s.agentSession.reset();
        s.firstPrompt = "";
        s.prompt = "";
        s.lastFailedPrompt = "";
        s.steerText = "";
        s.diagnostic = "";
        s.activeTool = "";
        s.activities.clear();
        s.promptTokens = s.completionTokens = s.cachedTokens = 0;
        s.contextWindow = 0;
        s.plan = s.output = s.thinking = s.report = "";
        s.thinkingExpanded = false;
        s.phase = null;
        s.progress = 0f;
        s.started = s.stopped = 0L;
        s.toolCount = 0;
        s.notice = false;
        s.status = tr("status.ready");
        s.failed = false;
        s.requestFailed = false;
        s.activityVersion++;
        s.thinkingVersion++;
        view.tab = 0;
        if(visible()) view.rebuild();
    }

    private boolean current(Session s, int epoch){
        return state == s && epoch == s.epoch && s.running();
    }

    public void cancelRequest(){
        if(!state.running()) return;
        state.epoch++;
        state.handle.cancel();
        if(question != null && !question.external) question.dismiss("Cancelled");
        state.finish(AgentResult.cancelled());
        autoSaveSession(state);
        state.notice = false;
        if(visible()) view.rebuild();
    }

    private void offer(PlayerQuestion q){
        if(question != null && question.pending()) q.dismiss("Player is answering another question");
        else if(q.external && (bridge == null || !Vars.state.isGame())) q.dismiss("No active game");
        else question = q;
    }

    boolean check(){
        // Runs directly on the Arc/GL UI thread — never call validateInGame() here or it self-deadlocks.
        MlogValidationResult result = new MlogValidator().validate(state.code, privileged, null,
            processor == null || !processor.isValid() ? null : new HashSet<>(ProcessorSnapshot.from(processor).linkNames()));
        lastValidatedSource = state.code == null ? "" : state.code;
        lastValidatedCompiled = result.compiledCode == null ? lastValidatedSource : result.compiledCode;
        state.diagnostics(result);
        state.status = tr(result.hasErrors() ? "status.validation-failed" : "valid");
        return !result.hasErrors();
    }

    private void confirm(String message, Runnable action){
        BaseDialog dialog = new BaseDialog("@confirm");
        final boolean[] fired = {false};
        dialog.cont.pane(Styles.smallPane, t -> t.add(message).wrap().growX().pad(8f))
            .grow().minSize(0f).maxWidth(500f).maxHeight(180f).get().setScrollingDisabled(true, false);
        dialog.buttons.defaults().minWidth(0f).maxWidth(185f).growX().height(48f).pad(2f);
        dialog.buttons.button("@cancel", Styles.grayt, dialog::hide);
        dialog.buttons.button("@ok", Styles.flatBordert, () -> {
            if(fired[0]) return;
            fired[0] = true;
            dialog.hide();
            action.run();
        }).name("mlogcopilot-confirm");
        dialog.addCloseListener();
        dialog.show();
    }

    void apply(){
        if(state.running() || !writable()) return;
        if(editor != null && editor.isShown() && isSugarCodeMode(editor)){
            error(tr("sugar-code-mode"));
            return;
        }
        if(!check()){ view.select(3); return; }
        Session s = state;
        String code = s.code, base = s.base;
        String stats = diffStats(view.cachedUnifiedDiff(base, code));
        String msg = tr("confirm") + "\n" + plain(target()) + (stats.isEmpty() ? "" : "\n" + stats);
        confirm(msg, () -> {
            if(state == s && !s.running() && base.equals(s.base) && code.equals(s.code)) write(code, false);
        });
    }

    private static String diffStats(String unified){
        if(unified == null || unified.isEmpty()) return "";
        int added = 0, removed = 0;
        for(String line : unified.split("\n")){
            if(line.startsWith("+++") || line.startsWith("---")) continue;
            if(line.startsWith("+")) added++;
            else if(line.startsWith("-")) removed++;
        }
        if(added == 0 && removed == 0) return "";
        return tr("diff-summary").replace("{0}", "+" + added).replace("{1}", "-" + removed);
    }

    void undo(){
        if(!state.running() && state.undo != null) write(state.undo, true);
    }

    private static boolean sameCode(String a, String b){
        return normalizeCode(a).equals(normalizeCode(b));
    }

    private static String normalizeCode(String value){
        if(value == null || value.isEmpty()) return "";
        String normalized = value.replace("\r\n", "\n").replace('\r', '\n');
        if(normalized.endsWith("\n")) normalized = normalized.substring(0, normalized.length() - 1);
        return normalized;
    }

    private String compileSugarPayload(String code){
        if(code != null && code.equals(lastValidatedSource) && lastValidatedCompiled != null && !lastValidatedCompiled.isEmpty()){
            return lastValidatedCompiled;
        }
        SugarBridge.CompileResult compiled = SugarBridge.compile(code);
        if(!compiled.ok){
            error(compiled.error);
            return null;
        }
        return compiled.compiled;
    }

    private void write(String code, boolean restoring){
        if(editor != null && editor.isShown() && isSugarCodeMode(editor)){
            error(tr("sugar-code-mode"));
            return;
        }
        if(!writable() || !sameCode(readTarget(), state.base)){
            error(tr("stale"));
            return;
        }
        String previous = state.base;
        boolean pending = false;
        boolean compiledSugar = false;
        if(editor != null && editor.isShown()){
            String payload = code;
            if(SugarBridge.containsSugar(code) && !isSugarEditor(editor)){
                payload = compileSugarPayload(code);
                if(payload == null) return;
                compiledSugar = true;
            }
            try{
                editor.canvas.load(payload);
                String saved = editor.canvas.save();
                if(!payload.trim().isEmpty() && (saved == null || saved.trim().isEmpty())){
                    throw new IllegalStateException("Editor canvas cleared unexpectedly");
                }
                state.base = saved == null ? "" : saved;
            }catch(RuntimeException ex){
                try{
                    editor.canvas.load(previous);
                }catch(RuntimeException ignored){
                }
                error(ex.getMessage());
                return;
            }
        }else{
            String payload = code;
            if(SugarBridge.containsSugar(code)){
                payload = compileSugarPayload(code);
                if(payload == null) return;
                compiledSugar = true;
            }
            String liveCurrent = processor == null || processor.code == null ? previous : processor.code;
            ApplyResult result = ProcessorApplier.apply(processor, Hashing.sha256(liveCurrent), payload);
            if(!result.isSuccess()){ error(result.message); return; }
            pending = result.status == ApplyStatus.UNKNOWN;
            if(!pending){
                state.base = payload;
            }
        }
        if(compiledSugar && !restoring){
            state.sourceDraft = code;
        }
        if(!pending){
            state.code = state.base;
        }
        state.undo = restoring ? null : previous;
        state.failed = false;
        state.diagnostic = "";
        state.status = tr(pending ? "pending" : restoring ? (editor != null && editor.isShown() ? "status.editor-restored" : "status.restored") : editor != null && editor.isShown() ? "status.editor-applied" : "applied");
        view.select(1);
    }

    private void autoSaveSession(Session s){
        if(s == null || s.code == null || s.code.trim().isEmpty()) return;
        if(s.code.equals(s.base) && !s.agentSession.hasHistory()) return;
        DraftStore.saveRecovery(target(), s.prompt, s.code);
    }

    private void autoSaveAllDirty(){
        if(state != null && state.code != null && !state.code.trim().isEmpty() && !state.code.equals(state.base)){
            DraftStore.saveRecovery(target(), state.prompt, state.code);
            return;
        }
        for(List<Session> list : sessionsByPos.values()){
            for(Session s : list){
                if(s != null && s.code != null && !s.code.trim().isEmpty() && !s.code.equals(s.base)){
                    DraftStore.saveRecovery(target(), s.prompt, s.code);
                    return;
                }
            }
        }
    }

    void openDraftManager(){
        if(state.running()) return;
        BaseDialog dialog = new BaseDialog(tr("drafts-title"));
        float dialogWidth = Math.min(560f, Math.max(260f, Workbench.width() - 32f));
        dialog.cont.pane(Styles.smallPane, root -> {
            root.top().left().margin(8f);
            root.defaults().growX().minWidth(0f).left();

            root.add(tr("save-current")).color(Pal.accent).padBottom(4f).row();
            TextField nameField = new TextField(DraftStore.defaultDraftName(target()));
            nameField.setMaxLength(80);
            root.table(saveRow -> {
                saveRow.add(nameField).growX().minWidth(0f).height(42f).padRight(6f);
                saveRow.button(tr("save-btn"), Icon.save, Styles.logict, () -> {
                    String saved = DraftStore.saveDraft(nameField.getText(), state.code);
                    if(saved.startsWith("ERR:")){
                        Vars.ui.showInfo(plain(saved.substring(4)));
                    }else{
                        state.status = tr("draft-saved").replace("{0}", saved);
                        dialog.hide();
                        openDraftManager();
                    }
                }).disabled(b -> state.code == null || state.code.trim().isEmpty()).height(42f).padLeft(2f);
            }).growX().padBottom(10f).row();

            DraftStore.RecoverySnapshot recovery = DraftStore.loadRecovery();
            if(recovery != null){
                root.add(tr("recovery-section")).color(Pal.accent).padBottom(4f).row();
                root.table(Styles.black6, card -> {
                    card.margin(8f);
                    String meta = DraftStore.formatTimestamp(recovery.savedAtMillis)
                        + (recovery.target.isEmpty() ? "" : "  " + recovery.target);
                    card.add(plain(meta)).color(Color.lightGray).wrap().growX().minWidth(0f).left().row();
                    if(!recovery.prompt.isEmpty()){
                        card.add(plain(mlogcopilot.util.TextUtil.limit(recovery.prompt, 80)))
                            .color(Color.white).wrap().growX().minWidth(0f).left().padTop(2f).row();
                    }
                    card.table(btns -> {
                        btns.button(tr("load-btn"), Styles.flatBordert, () -> {
                            loadCodeIntoDraft(recovery.code, tr("draft-recovered"));
                            dialog.hide();
                        }).height(36f).growX().padRight(4f);
                        btns.button("@copy", Styles.cleart, () -> {
                            Core.app.setClipboardText(Workbench.cleanCodeForClipboard(recovery.code));
                            state.status = tr("copied");
                        }).height(36f).padRight(4f);
                        btns.button(Icon.trash, Styles.cleari, () -> {
                            DraftStore.clearRecovery();
                            dialog.hide();
                            openDraftManager();
                        }).size(36f);
                    }).growX().padTop(6f);
                }).growX().padBottom(10f).row();
            }

            List<AgentSession.Checkpoint> checkpoints = state.agentSession.checkpoints();
            if(!checkpoints.isEmpty()){
                root.add(tr("checkpoints-section")).color(Pal.accent).padBottom(4f).row();
                for(int i = checkpoints.size() - 1; i >= 0; i--){
                    AgentSession.Checkpoint cp = checkpoints.get(i);
                    root.table(Styles.black6, row -> {
                        row.margin(6f);
                        String title = (cp.label.isEmpty() ? "Checkpoint" : cp.label)
                            + "  [gray]" + DraftStore.formatTimestamp(cp.createdAtMillis) + "[]";
                        row.add(title).wrap().growX().minWidth(0f).left().padRight(6f);
                        row.button(tr("load-btn"), Styles.flatBordert, () -> {
                            loadCodeIntoDraft(cp.code, tr("draft-loaded").replace("{0}", cp.label));
                            dialog.hide();
                        }).height(34f).padRight(4f);
                        row.button(Icon.copy, Styles.cleari, () -> {
                            Core.app.setClipboardText(Workbench.cleanCodeForClipboard(cp.code));
                            state.status = tr("copied");
                        }).size(34f);
                    }).growX().padBottom(4f).row();
                }
                root.add("").height(6f).row();
            }

            root.add(tr("saved-section")).color(Pal.accent).padBottom(4f).row();
            List<DraftStore.SavedDraft> savedDrafts = DraftStore.listSaved();
            if(savedDrafts.isEmpty()){
                root.add(tr("saved-empty")).color(Color.lightGray).wrap().growX().minWidth(0f).left().padBottom(6f).row();
            }else{
                for(DraftStore.SavedDraft item : savedDrafts){
                    root.table(Styles.black6, row -> {
                        row.margin(6f);
                        row.table(info -> {
                            info.left();
                            info.add(plain(item.fileName)).wrap().growX().minWidth(0f).left().labelAlign(Align.left).row();
                            info.add("[gray]" + item.lineCount + " L  " + DraftStore.formatTimestamp(item.lastModified) + "[]")
                                .left().row();
                        }).growX().minWidth(0f).padRight(6f);
                        row.button(tr("load-btn"), Styles.flatBordert, () -> {
                            loadCodeIntoDraft(item.code, tr("draft-loaded").replace("{0}", item.fileName));
                            dialog.hide();
                        }).height(34f).padRight(4f);
                        row.button(Icon.copy, Styles.cleari, () -> {
                            Core.app.setClipboardText(Workbench.cleanCodeForClipboard(item.code));
                            state.status = tr("copied");
                        }).size(34f).padRight(2f);
                        row.button(Icon.trash, Styles.cleari, () -> {
                            DraftStore.deleteSaved(item.fileName);
                            dialog.hide();
                            openDraftManager();
                        }).size(34f);
                    }).growX().padBottom(4f).row();
                }
            }
        }).width(dialogWidth).maxHeight(Math.max(200f, Workbench.height() - 160f)).grow().get().setScrollingDisabled(true, false);
        dialog.buttons.button("@close", Styles.grayt, dialog::hide).size(160f, 46f);
        dialog.addCloseListener();
        dialog.show();
    }

    private void loadCodeIntoDraft(String code, String statusText){
        if(code == null) return;
        state.code = code;
        state.diagnostic = "";
        state.failed = false;
        state.status = statusText;
        view.select(1);
    }

    void restore(){
        Session s = state;
        confirm(tr("reload-confirm"), () -> {
            if(s != state || s.running()) return;
            if(writable()){
                String latest = readTarget();
                if(!s.base.equals(latest)) s.undo = null;
                s.base = latest;
            }
            s.code = s.base;
            s.diagnostic = "";
            s.status = tr("status.ready");
            s.failed = false;
            view.select(1);
        });
    }

    private void error(String message){
        state.failed = true;
        state.status = message == null ? tr("phase.error") : message;
        Vars.ui.showInfo(plain(state.status));
    }

    void mcpSettings(){
        BaseDialog dialog = new BaseDialog("AskUser MCP");
        dialog.cont.pane(Styles.smallPane, t -> {
            t.defaults().growX().pad(6f);
            t.add(tr("mcp-help")).wrap().color(Color.lightGray).row();
            if(bridge != null){
                t.button(tr("mcp-copy"), Styles.flatt, () -> {
                    if(bridge != null) Core.app.setClipboardText(bridge.connection());
                    dialog.hide();
                }).height(48f).row();
                t.button(tr("mcp-off"), () -> { closeMcp(); dialog.hide(); }).height(48f);
            }else{
                t.button(tr("mcp-on"), () -> {
                    try{
                        bridge = new AskUserBridge(q -> Core.app.post(() -> offer(q)));
                        dialog.hide();
                        mcpSettings();
                    }catch(Exception e){
                        Log.warn("[MlogCopilot] MCP unavailable: @", e.getClass().getSimpleName());
                        Vars.ui.showInfo(tr("mcp-error"));
                    }
                }).height(48f);
            }
        }).grow().maxWidth(520f).get().setScrollingDisabled(true, false);
        dialog.addCloseButton();
        dialog.show();
    }

    private void closeMcp(){
        if(bridge != null) bridge.close();
        bridge = null;
    }
}
