package mlogcopilot.ui;

import arc.Core;
import arc.graphics.Color;
import arc.input.KeyCode;
import arc.scene.event.InputEvent;
import arc.scene.event.InputListener;
import arc.scene.ui.*;
import arc.scene.ui.layout.*;
import arc.util.Align;
import mindustry.gen.Icon;
import mindustry.gen.Tex;
import mindustry.graphics.Pal;
import mindustry.ui.Bar;
import mindustry.ui.Styles;
import mindustry.ui.dialogs.BaseDialog;
import mlogcopilot.agent.AgentTask;
import mlogcopilot.util.TextUtil;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import static mlogcopilot.ui.Session.*;

/** Uses scene units throughout. Compact layouts share the same editor and workflow state. */
final class Workbench extends BaseDialog{
    private static final int THINKING_CHUNK_SIZE = 420;
    private static final long THINKING_SYNC_INTERVAL_MS = 180L;
    private static final int DIFF_LINES_PER_CHUNK = 32;
    private static final int MAX_RENDERED_DIFF_LINES = 600;
    private static final int DIAG_LINES_PER_CHUNK = 24;
    private static final int MAX_RENDERED_DIAG_LINES = 300;

    private static final class CardSlot{
        final Table wrapper;
        int renderedRevision;
        CardSlot(Table wrapper, int renderedRevision){
            this.wrapper = wrapper;
            this.renderedRevision = renderedRevision;
        }
    }

    private static final class ThinkingState{
        boolean shown;
        boolean expanded;
        int renderedVersion = -1;
        long lastSyncMs;
        Label headerMeta;
        ScrollPane pane;
        Table chunkTable;
        final List<Label> chunkLabels = new ArrayList<Label>();
        final List<String> chunkTexts = new ArrayList<String>();
    }

    private final CopilotDialog owner;
    private final Table frame = new Table();
    int tab;
    private int layout;
    private int column;
    private TextArea composer;
    private String diff = "";
    private String cachedDiffBase = "", cachedDiffCode = "";

    Workbench(CopilotDialog owner){
        super("");
        this.owner = owner;
        clearChildren();
        margin(0f);
        add(frame).grow().minSize(0f);
        addCloseListener();
        keyDown(KeyCode.enter, () -> {
            if(Core.input.ctrl() && isShown() && CopilotHud.topmostVisibleDialog() == this && !owner.state.running()
                && (Core.scene.getKeyboardFocus() == composer || !(Core.scene.getKeyboardFocus() instanceof TextArea))){
                owner.start();
            }
        });
        hidden(owner::flushAutoCache);
        update(() -> {
            owner.pollAutoCache();
            if(isShown() && !Core.input.isShowingTextInput()
                && !(Core.scene.getKeyboardFocus() instanceof TextField)
                && (layout != layout(width(), height()) || column != columnWidth(width()))){
                rebuild();
            }
        });
    }

    static float width(){ return Core.scene.root.getWidth() / Scl.scl(); }
    static float height(){ return Core.scene.root.getHeight() / Scl.scl(); }
    private static int columnWidth(float width){
        // Keep the agent rail stable while the window is being dragged.
        if(width < 860f) return 0;
        return width >= 1240f ? 460 : width >= 1020f ? 408 : 350;
    }

    static int layout(float width, float height){
        return (width >= 860f ? 1 : 0) | (height < 510f ? 2 : 0) | (width < 430f ? 4 : 0);
    }

    static String clipboardPayload(int page, String code, String diagnostic){
        if(page == 3 && diagnostic != null && !diagnostic.isEmpty()) return diagnostic;
        return cleanCodeForClipboard(code);
    }

    static String cleanCodeForClipboard(String code){
        if(code == null || code.isEmpty()) return "";
        String normalized = code.replace("\r\n", "\n").replace('\r', '\n');
        StringBuilder out = new StringBuilder(normalized.length());
        String[] lines = normalized.split("\n", -1);
        for(String line : lines){
            if(line.trim().isEmpty()) continue;
            if(out.length() > 0) out.append('\n');
            out.append(line);
        }
        return out.toString();
    }

    String cachedUnifiedDiff(String base, String code){
        String safeBase = base == null ? "" : base;
        String safeCode = code == null ? "" : code;
        if(!safeBase.equals(cachedDiffBase) || !safeCode.equals(cachedDiffCode)){
            diff = safeBase.equals(safeCode) ? tr("no-changes") : DiffUtil.unified(safeBase, safeCode);
            cachedDiffBase = safeBase;
            cachedDiffCode = safeCode;
        }
        return diff;
    }

    void select(int index){
        owner.flushAutoCache();
        tab = index;
        if(isShown()) rebuild();
    }

    void rebuild(){
        Session s = owner.state;
        layout = layout(width(), height());
        column = columnWidth(width());
        boolean split = (layout & 1) != 0, low = (layout & 2) != 0, narrow = (layout & 4) != 0;
        frame.clearChildren();
        frame.background(Styles.black);
        frame.margin(low || narrow ? 4f : 14f);
        Table root = new Table();
        frame.add(root).grow().minSize(0f).maxWidth(1580f).maxHeight(1100f);
        root.table(Styles.black6, head -> {
            head.image(Icon.terminal).color(Pal.accent).size(24f).pad(8f);
            if(!narrow) head.add("MLOG  [accent]/[]  COPILOT").padRight(14f);
            head.label(() -> plain(owner.target())).color(Color.lightGray).ellipsis(true).minWidth(0f).growX().left();
            if(split){
                head.label(() -> plain(s.running() ? s.model : CopilotSettings.model())).ellipsis(true)
                    .width(210f).labelAlign(Align.right).color(Pal.accent).padRight(12f);
            }else if(width() >= 600f){
                head.label(() -> plain(TextUtil.limit(s.running() ? s.model : CopilotSettings.model(), 18))).ellipsis(true)
                    .maxWidth(140f).labelAlign(Align.right).color(Pal.accent).padRight(8f);
            }
            head.button("MCP", Styles.cleart, owner::mcpSettings).size(narrow ? 50f : 64f, 42f).tooltip("AskUser MCP");
            head.button(Icon.settings, Styles.cleari, MlogCopilotSettings::open).size(42f).tooltip("@mlogcopilot.settings");
            head.button(Icon.downOpen, Styles.cleari, this::hide).size(42f).tooltip("@mlogcopilot.minimize");
        }).growX().row();
        root.add(new Bar(() -> "", () -> s.failed ? Pal.remove : Pal.accent, () -> s.progress))
            .height(5f).growX().padBottom(low ? 3f : 6f).row();

        DraftStore.RecoverySnapshot recovery = owner.pendingRecoveryBanner();
        if(recovery != null){
            root.table(Styles.black6, banner -> {
                banner.margin(5f, 8f, 5f, 8f);
                banner.image(Tex.whiteui).color(Pal.accent).width(4f).growY().padRight(6f);
                String meta = (recovery.target.isEmpty() ? "" : recovery.target + " · ")
                    + DraftStore.formatTimestamp(recovery.savedAtMillis) + " · " + recovery.lineCount + "L";
                if(low){
                    banner.add("[accent]" + tr("recovery-banner") + "[]  [lightgray]" + plain(meta) + "[]")
                        .ellipsis(true).growX().minWidth(0f).left().padRight(6f);
                }else{
                    banner.add("[accent]" + tr("recovery-banner") + "[]  [lightgray]" + plain(meta) + "[]")
                        .wrap().growX().minWidth(0f).left().padRight(6f);
                }
                banner.button(tr("recover-now"), Styles.logict, () -> owner.applyRecoveryBanner(recovery))
                    .height(34f).padRight(4f);
                banner.button(Icon.copy, Styles.cleari, () -> {
                    Core.app.setClipboardText(cleanCodeForClipboard(recovery.code));
                    s.status = tr("copied");
                }).size(34f).tooltip("@copy").padRight(2f);
                banner.button(Icon.cancel, Styles.cleari, owner::dismissRecoveryBanner)
                    .size(34f).tooltip("@close");
            }).growX().padBottom(low ? 3f : 6f).row();
        }

        root.table(body -> {
            if(split){
                Table agent = new Table(Styles.grayPanel);
                workflow(agent, s, low);
                body.add(agent).width(column).minHeight(0f).growY().padRight(8f);
            }
            body.table(Styles.grayPanel, review -> {
                review.margin(low ? 4f : 8f);
                int page = split ? Math.max(1, tab) : tab;
                review.table(nav -> {
                    String[] labels = {"task", "draft", "diff", "diagnostics"};
                    for(int i = split ? 1 : 0; i < labels.length; i++){
                        int index = i;
                        TextButton button = nav.button(tr(labels[i]), Styles.flatTogglet, () -> select(index))
                            .checked(i == page).minWidth(0f).growX().height(low ? 36f : 42f).padRight(2f).get();
                        button.getLabel().setEllipsis(true);
                    }
                }).growX().row();
                if(page == 0) workflow(review, s, low);
                else review(review, s, page, low, narrow);
            }).grow().minSize(0f);
        }).grow().minSize(0f).row();
        root.table(foot -> {
            foot.label(s::summary).color(Pal.accent).ellipsis(true).growX().minWidth(0f).left();
            if(!narrow) foot.label(() -> plain(s.status)).color(s.failed ? Pal.remove : Color.lightGray)
                .ellipsis(true).minWidth(0f).growX().labelAlign(Align.right);
        }).height(low ? 24f : 33f).growX().padTop(2f);
    }

    private void workflow(Table t, Session s, boolean low){
        t.margin(8f);
        if(!low && (layout & 1) != 0){
            t.table(hdr -> {
                hdr.add(tr("task")).color(Pal.accent).left().growX();
                if(s.agentSession.hasHistory()){
                    hdr.add("[gray]" + tr("turn") + " " + s.agentSession.turnCount() + "[]").right().padRight(6f);
                }
            }).growX().pad(4f).row();
        }
        t.table(modes -> {
            mode(modes, s, "generate", AgentTask.GENERATE);
            mode(modes, s, "modify", AgentTask.MODIFY_SELECTION);
            mode(modes, s, "analyze", AgentTask.ANALYZE_BUG);
            int count = owner.currentSessions().size();
            String sessionLabel = count > 1 ? (tr("sessions") + " #" + s.index) : tr("sessions");
            modes.button(sessionLabel, Styles.flatBordert, owner::openSessionPicker)
                .disabled(b -> s.running()).growX().minWidth(0f)
                .height(38f).get().getLabel().setEllipsis(true);
        }).growX().padTop(4f).row();
        if(low){
            t.pane(Styles.smallPane, content -> {
                compose(content, s, true);
                feed(content, s);
            }).grow().minSize(0f).get().setScrollingDisabled(true, false);
        }else{
            compose(t, s, false);
            t.pane(Styles.smallPane, feed -> feed(feed, s)).grow().minSize(0f).get().setScrollingDisabled(true, false);
        }
    }

    private void mode(Table t, Session s, String label, AgentTask task){
        t.button(tr(label), Styles.logicTogglet, () -> s.mode = task)
            .checked(b -> s.mode == task).disabled(b -> s.running()).growX().minWidth(0f)
            .height(38f).padRight(2f).get().getLabel().setEllipsis(true);
    }

    private void compose(Table t, Session s, boolean low){
        TextArea prompt = composer = area(s.prompt);
        prompt.setMaxLength(8000);
        prompt.setMessageText(tr("prompt-hint"));
        prompt.changed(() -> s.prompt = prompt.getText());
        t.add(prompt).minWidth(0f).growX().height(low ? 78f : 104f).padTop(7f).row();
        t.table(actions -> {
            if(s.running()){
                actions.button(tr("stop"), Icon.cancel, Styles.flatt, owner::cancelRequest).growX().height(44f);
            }else{
                actions.button(tr("run"), Icon.play, Styles.logict, owner::start)
                    .name("mlogcopilot-run").growX().height(44f).tooltip("Ctrl + Enter");
                if(s.requestFailed && !s.lastFailedPrompt.isEmpty()){
                    actions.button(tr("retry"), Icon.refresh, Styles.flatBordert, owner::retryLast)
                        .height(44f).padLeft(4f);
                }
                actions.button(Icon.cancel, Styles.cleari, () -> { prompt.setText(""); s.prompt = ""; })
                    .size(44f).tooltip("@mlogcopilot.clear");
            }
        }).growX().padTop(5f).padBottom(4f).row();

        if(s.running()){
            t.table(steerRow -> {
                TextField steerField = new TextField(s.steerText);
                steerField.setMaxLength(1000);
                steerField.setMessageText(tr("steer-hint"));
                steerField.changed(() -> s.steerText = steerField.getText());
                Runnable sendSteer = () -> {
                    String text = steerField.getText().trim();
                    if(!text.isEmpty() && owner.steer(text)){
                        steerField.setText("");
                    }
                };
                steerField.addListener(new InputListener(){
                    @Override public boolean keyDown(InputEvent event, KeyCode keycode){
                        if(keycode == KeyCode.enter){
                            sendSteer.run();
                            return true;
                        }
                        return false;
                    }
                });
                steerRow.add(steerField).growX().minWidth(0f).height(38f).padRight(4f);
                steerRow.button(tr("steer-send"), Styles.flatBordert, sendSteer)
                    .disabled(b -> steerField.getText().trim().isEmpty())
                    .height(38f).padLeft(2f).padRight(2f);
            }).growX().padBottom(6f).row();
        }
    }

    private void feed(Table feed, Session s){
        feed.top().left();
        feed.defaults().growX().left().pad(4f);
        feed.table(statusRow -> {
            statusRow.label(() -> plain(s.status.isEmpty() ? tr("start-help") : s.status))
                .color(s.failed ? Pal.remove : Pal.accent).wrap().growX().minWidth(0f).left();
            statusRow.label(() -> plain(s.tokenSummary())).color(Color.valueOf("64b5f6")).right().padLeft(8f);
        }).growX().minWidth(0f).row();
        if(s.phase == null && !s.agentSession.hasHistory()){
            feed.add(tr("quick")).color(Color.lightGray).padTop(12f).row();
            template(feed, "example-display", AgentTask.GENERATE);
            template(feed, "example-repair", AgentTask.MODIFY_SELECTION);
            template(feed, "example-audit", AgentTask.ANALYZE_BUG);
        }
        if(!s.report.isEmpty()){
            feed.button(tr("copy-report"), Styles.cleart, () -> Core.app.setClipboardText(s.report)).height(38f).row();
            feed.add(plain(TextUtil.limit(s.report, 24000))).wrap().row();
        }

        // Collapsible, scrollable, chunked thinking preview (throttled & memory-bounded)
        Table thinkingBox = new Table();
        thinkingBox.top().left();
        ThinkingState thinkingState = new ThinkingState();
        thinkingState.expanded = s.thinkingExpanded;
        thinkingBox.update(() -> updateThinkingBox(thinkingBox, s, thinkingState));
        updateThinkingBox(thinkingBox, s, thinkingState);
        feed.add(thinkingBox).growX().minWidth(0f).left().row();

        // Compact capped plan & streaming output previews (update only when text changes)
        Label planLbl = new Label("");
        planLbl.setWrap(true);
        planLbl.setColor(Pal.accent);
        String[] lastPlan = {""};
        planLbl.update(() -> {
            if(!s.plan.equals(lastPlan[0])){
                lastPlan[0] = s.plan;
                planLbl.setText(plain(TextUtil.limit(s.plan, 600)));
            }
        });
        if(!s.plan.isEmpty()){
            lastPlan[0] = s.plan;
            planLbl.setText(plain(TextUtil.limit(s.plan, 600)));
        }
        feed.add(planLbl).growX().minWidth(0f).left().row();

        Label outputLbl = new Label("");
        outputLbl.setWrap(true);
        outputLbl.setColor(Color.lightGray);
        String[] lastOutput = {""};
        outputLbl.update(() -> {
            if(!s.output.equals(lastOutput[0])){
                lastOutput[0] = s.output;
                outputLbl.setText(plain(TextUtil.limit(s.output, 700)));
            }
        });
        if(!s.output.isEmpty()){
            lastOutput[0] = s.output;
            outputLbl.setText(plain(TextUtil.limit(s.output, 700)));
        }
        feed.add(outputLbl).growX().minWidth(0f).left().row();

        // Incremental activity card container (no full clearChildren jitter on single-card updates)
        Table activityList = new Table();
        activityList.top().left();
        Map<Session.Activity, CardSlot> cardSlots = new IdentityHashMap<>();
        int[] renderedVersion = {-1};
        int[] renderedCount = {-1};
        activityList.update(() -> {
            if(renderedVersion[0] == s.activityVersion) return;
            renderedVersion[0] = s.activityVersion;
            syncActivityCards(activityList, s, cardSlots, renderedCount);
        });
        syncActivityCards(activityList, s, cardSlots, renderedCount);
        renderedVersion[0] = s.activityVersion;
        feed.add(activityList).growX().minWidth(0f).left().row();
    }

    private void updateThinkingBox(Table box, Session s, ThinkingState st){
        boolean hasThinking = !s.thinking.isEmpty();
        if(hasThinking != st.shown || s.thinkingExpanded != st.expanded){
            st.shown = hasThinking;
            st.expanded = s.thinkingExpanded;
            st.renderedVersion = -1;
            st.lastSyncMs = 0L;
            rebuildThinkingBox(box, s, st);
            return;
        }
        if(!hasThinking || st.renderedVersion == s.thinkingVersion) return;
        long now = System.currentTimeMillis();
        if(s.running() && st.lastSyncMs > 0L && now - st.lastSyncMs < THINKING_SYNC_INTERVAL_MS){
            return;
        }
        st.renderedVersion = s.thinkingVersion;
        st.lastSyncMs = now;
        if(st.headerMeta != null){
            st.headerMeta.setText(thinkingHeaderText(s));
        }
        if(st.expanded && st.pane != null && st.chunkTable != null){
            syncThinkingChunks(s, st);
        }
    }

    private void rebuildThinkingBox(Table box, Session s, ThinkingState st){
        box.clearChildren();
        st.headerMeta = null;
        st.pane = null;
        st.chunkTable = null;
        st.chunkLabels.clear();
        st.chunkTexts.clear();
        if(s.thinking.isEmpty()) return;

        Table card = new Table(Styles.black6);
        card.top().left();
        card.image(Tex.whiteui).color(Color.valueOf("9fa8da")).width(3f).growY().padRight(4f);
        card.table(inner -> {
            inner.top().left().margin(5f, 7f, 5f, 7f);
            inner.defaults().growX().minWidth(0f).left();

            Table header = new Table();
            header.left();
            st.headerMeta = header.add(thinkingHeaderText(s)).growX().minWidth(0f).left().get();
            header.clicked(() -> s.thinkingExpanded = !s.thinkingExpanded);
            inner.add(header).growX().minWidth(0f).minHeight(34f).left().row();

            if(s.thinkingExpanded){
                Table chunks = new Table();
                chunks.top().left().marginRight(6f);
                chunks.defaults().growX().minWidth(0f).left();
                ScrollPane pane = new ScrollPane(chunks, Styles.smallPane);
                pane.setScrollingDisabled(true, false);
                pane.setFadeScrollBars(false);
                pane.setCancelTouchFocus(false);
                pane.addListener(new InputListener(){
                    @Override public boolean scrolled(InputEvent event, float x, float y, float amountX, float amountY){
                        float maxY = pane.getMaxY();
                        if(maxY > 0.5f && ((amountY < 0f && pane.getScrollY() > 0.5f) || (amountY > 0f && pane.getScrollY() < maxY - 0.5f))){
                            event.stop();
                        }
                        return false;
                    }
                });
                st.chunkTable = chunks;
                st.pane = pane;
                float maxH = (layout & 2) != 0 ? 150f : 220f;
                inner.add(pane).growX().minWidth(0f).maxHeight(maxH).minHeight(48f).padTop(4f).row();
                syncThinkingChunks(s, st);
            }
        }).growX().minWidth(0f);
        st.renderedVersion = s.thinkingVersion;
        st.lastSyncMs = System.currentTimeMillis();
        box.add(card).growX().minWidth(0f).padBottom(4f).row();
    }

    private String thinkingHeaderText(Session s){
        String chevron = s.thinkingExpanded ? "[[-]" : "[[+]";
        int len = s.thinking.length();
        String size = len >= 1000 ? (len / 1000) + "." + ((len % 1000) / 100) + "k" : String.valueOf(len);
        return "[#9fa8da]" + tr("thinking-preview") + "[]  [gray]" + size + "  " + chevron + "[]";
    }

    private void syncThinkingChunks(Session s, ThinkingState st){
        ScrollPane pane = st.pane;
        Table chunkTable = st.chunkTable;
        boolean followBottom = s.running() && (pane.getMaxY() <= 1f || pane.getScrollY() >= pane.getMaxY() - 28f);
        List<String> next = chunkThinking(s.thinking);
        int common = Math.min(st.chunkLabels.size(), next.size());
        for(int i = 0; i < common; i++){
            String escaped = plain(next.get(i));
            if(!escaped.equals(st.chunkTexts.get(i))){
                st.chunkTexts.set(i, escaped);
                st.chunkLabels.get(i).setText(escaped);
            }
        }
        if(next.size() > st.chunkLabels.size()){
            for(int i = st.chunkLabels.size(); i < next.size(); i++){
                String escaped = plain(next.get(i));
                Label lbl = new Label(escaped);
                lbl.setWrap(true);
                lbl.setColor(Color.lightGray);
                lbl.setAlignment(Align.topLeft);
                st.chunkLabels.add(lbl);
                st.chunkTexts.add(escaped);
                chunkTable.add(lbl).growX().minWidth(0f).left().padBottom(2f).row();
            }
        }else if(next.size() < st.chunkLabels.size()){
            while(st.chunkLabels.size() > next.size()){
                int last = st.chunkLabels.size() - 1;
                Label removed = st.chunkLabels.remove(last);
                st.chunkTexts.remove(last);
                chunkTable.removeChild(removed);
            }
        }
        if(followBottom){
            chunkTable.invalidateHierarchy();
            pane.layout();
            pane.setScrollY(pane.getMaxY());
        }
    }

    static List<String> chunkThinking(String text){
        List<String> out = new ArrayList<String>();
        if(text == null || text.isEmpty()) return out;
        int len = text.length();
        int start = 0;
        while(start < len){
            int end = Math.min(len, start + THINKING_CHUNK_SIZE);
            if(end < len){
                int nl = text.lastIndexOf('\n', end);
                if(nl > start + (THINKING_CHUNK_SIZE / 2)){
                    end = nl + 1;
                }else{
                    int sp = text.lastIndexOf(' ', end);
                    if(sp > start + (THINKING_CHUNK_SIZE / 2)){
                        end = sp + 1;
                    }
                }
            }
            out.add(text.substring(start, end));
            start = end;
        }
        return out;
    }

    private void syncActivityCards(Table container, Session s, Map<Session.Activity, CardSlot> slots, int[] renderedCount){
        boolean structureChanged = renderedCount[0] != s.activities.size();
        if(!structureChanged){
            for(Session.Activity item : s.activities){
                if(!slots.containsKey(item)){
                    structureChanged = true;
                    break;
                }
            }
        }
        if(structureChanged){
            container.clearChildren();
            container.top().left();
            container.defaults().growX().minWidth(0f).left().padBottom(6f);
            Map<Session.Activity, CardSlot> nextSlots = new IdentityHashMap<>();
            for(Session.Activity item : s.activities){
                CardSlot slot = slots.get(item);
                if(slot == null){
                    Table wrapper = new Table();
                    fillActivityCard(wrapper, item, s);
                    slot = new CardSlot(wrapper, item.revision);
                }else if(slot.renderedRevision != item.revision){
                    fillActivityCard(slot.wrapper, item, s);
                    slot.renderedRevision = item.revision;
                }
                nextSlots.put(item, slot);
                container.add(slot.wrapper).growX().minWidth(0f).row();
            }
            slots.clear();
            slots.putAll(nextSlots);
            renderedCount[0] = s.activities.size();
        }else{
            // In-place update of only the changed card(s), keeping scroll position steady.
            for(Session.Activity item : s.activities){
                CardSlot slot = slots.get(item);
                if(slot != null && slot.renderedRevision != item.revision){
                    fillActivityCard(slot.wrapper, item, s);
                    slot.renderedRevision = item.revision;
                }
            }
        }
    }

    private void fillActivityCard(Table wrapper, Session.Activity item, Session s){
        wrapper.clearChildren();
        wrapper.top().left();
        if(item.kind == Session.Activity.Kind.TOOL){
            Color accentColor = item.status == Session.Activity.Status.RUNNING ? Pal.accent
                : item.status == Session.Activity.Status.OK ? Color.valueOf("87e4af") : Color.valueOf("ff928b");
            String badge = item.status == Session.Activity.Status.RUNNING ? "[accent]...[]"
                : item.status == Session.Activity.Status.OK ? "[#87e4af]OK[]" : "[#ff928b]ERR[]";
            String chevron = item.expanded ? "[[-]" : "[[+]";

            Table card = new Table(Styles.black6);
            card.top().left();
            card.image(Tex.whiteui).color(accentColor).width(4f).growY().padRight(2f);
            card.table(inner -> {
                inner.top().left().margin(6f, 8f, 6f, 8f);
                inner.defaults().growX().minWidth(0f).left();
                inner.table(header -> {
                    header.left();
                    header.add(badge + "  " + plain(item.title)).ellipsis(true).growX().minWidth(0f).left();
                    header.add("[gray]" + item.time + "  " + chevron + "[]").right().padLeft(8f);
                }).growX().minWidth(0f).row();

                if(!item.expanded){
                    if(!item.args.isEmpty()){
                        inner.add(plain(TextUtil.limit(item.args, 68)))
                            .color(Color.lightGray).ellipsis(true).growX().minWidth(0f).padTop(2f).left().row();
                    }
                }else{
                    if(!item.args.isEmpty()){
                        inner.add(plain(TextUtil.limit(item.args, 240)))
                            .color(Color.lightGray).wrap().growX().minWidth(0f).padTop(4f).left().row();
                    }
                    inner.image(Tex.whiteui).color(Color.darkGray).height(1f).growX().padTop(4f).padBottom(4f).row();
                    String body = item.detail.isEmpty()
                        ? (item.status == Session.Activity.Status.RUNNING ? tr("phase.tool_call") : "")
                        : plain(TextUtil.limit(item.detail, 600));
                    if(!body.isEmpty()){
                        inner.add(body).color(Color.lightGray).wrap().growX().minWidth(0f).left().row();
                    }
                }
            }).growX().minWidth(0f);

            card.clicked(() -> {
                item.expanded = !item.expanded;
                item.revision++;
                s.activityVersion++;
            });
            wrapper.add(card).growX().minWidth(0f).row();
        }else if(item.kind == Session.Activity.Kind.COMPACT){
            Table banner = new Table(Styles.black6);
            banner.top().left();
            banner.image(Tex.whiteui).color(Color.valueOf("64b5f6")).width(4f).growY().padRight(4f);
            banner.table(inner -> {
                inner.top().left().margin(5f, 8f, 5f, 8f);
                inner.add("[#64b5f6]COMPACT[]  " + plain(item.args) + "  [gray]" + item.time + "[]")
                    .wrap().growX().minWidth(0f).left();
            }).growX().minWidth(0f);
            wrapper.add(banner).growX().minWidth(0f).row();
        }else{
            Color tint = item.status == Session.Activity.Status.ERROR ? Pal.remove : Color.lightGray;
            wrapper.add(plain(item.time + "   " + item.title)).color(tint).wrap().growX().minWidth(0f).padLeft(4f).row();
        }
    }

    private void template(Table feed, String key, AgentTask mode){
        feed.button(tr(key), Icon.right, Styles.flatt, () -> {
            owner.state.mode = mode;
            owner.state.prompt = tr(key + "-prompt");
            composer.setText(owner.state.prompt);
            Core.scene.setKeyboardFocus(composer);
        }).minHeight(46f).minWidth(0f).growX().get().getLabel().setWrap(true);
        feed.row();
    }

    private void review(Table t, Session s, int page, boolean low, boolean narrow){
        if(page == 1){
            TextArea code = area(s.code);
            code.setMaxLength(131072);
            code.setMessageText(tr("code-hint"));
            code.changed(() -> { s.code = code.getText(); s.diagnostic = ""; owner.markDraftDirty(); });
            code.setDisabled(s.running());
            t.add(code).padTop(6f).minSize(0f).grow().row();
        }else{
            if(page == 2){
                cachedUnifiedDiff(s.base, s.code);
            }
            if(page == 3 && s.diagnostic.isEmpty() && !s.code.trim().isEmpty()) owner.check();
            t.pane(Styles.smallPane, details -> {
                details.top().left().margin(7f);
                if(page == 2){
                    renderChunkedDiff(details, diff);
                }else{
                    String diag = s.diagnostic.isEmpty() ? tr("no-diagnostics") : s.diagnostic;
                    renderChunkedPlain(details, diag, DIAG_LINES_PER_CHUNK, MAX_RENDERED_DIAG_LINES);
                }
            }).grow().minSize(0f).padTop(6f).get().setScrollingDisabled(true, false);
            t.row();
        }
        t.table(actions -> {
            float size = low || narrow ? 36f : 44f;
            if(narrow){
                actions.table(icons -> {
                    icons.defaults().size(size).padRight(2f);
                    icons.button(Icon.copy, Styles.cleari, () -> {
                        Core.app.setClipboardText(clipboardPayload(page, s.code, s.diagnostic));
                        s.status = tr("copied");
                    }).tooltip("@copy");
                    icons.button(Icon.save, Styles.cleari, owner::openDraftManager)
                        .disabled(b -> s.running()).tooltip("@mlogcopilot.save-drafts");
                    icons.button(Icon.refresh, Styles.cleari, owner::restore)
                        .disabled(b -> s.running()).tooltip("@mlogcopilot.reload");
                    icons.button(Icon.undo, Styles.cleari, owner::undo)
                        .disabled(b -> s.running() || s.undo == null || !owner.writable()).tooltip("@mlogcopilot.undo");
                    icons.button(Icon.book, Styles.cleari, () -> { owner.check(); select(3); })
                        .disabled(b -> s.running()).tooltip("@mlogcopilot.diagnostics");
                }).left().row();
                actions.button(tr("apply"), Icon.ok, Styles.logict, owner::apply).name("mlogcopilot-apply")
                    .height(38f).minWidth(0f).growX().padTop(4f)
                    .disabled(b -> s.running() || s.code.equals(s.base) || !owner.writable()).tooltip("@mlogcopilot.apply");
            }else{
                actions.button(Icon.copy, Styles.cleari, () -> {
                    Core.app.setClipboardText(clipboardPayload(page, s.code, s.diagnostic));
                    s.status = tr("copied");
                }).size(size).tooltip("@copy");
                actions.button(Icon.save, Styles.cleari, owner::openDraftManager)
                    .disabled(b -> s.running()).size(size).tooltip("@mlogcopilot.save-drafts");
                actions.button(Icon.refresh, Styles.cleari, owner::restore)
                    .disabled(b -> s.running()).size(size).tooltip("@mlogcopilot.reload");
                actions.button(Icon.undo, Styles.cleari, owner::undo)
                    .disabled(b -> s.running() || s.undo == null || !owner.writable()).size(size).tooltip("@mlogcopilot.undo");
                actions.button(Icon.book, Styles.cleari, () -> { owner.check(); select(3); })
                    .disabled(b -> s.running()).size(size).tooltip("@mlogcopilot.diagnostics");
                actions.button(tr("apply"), Icon.ok, Styles.logict, owner::apply).name("mlogcopilot-apply")
                    .height(size).minWidth(0f).growX()
                    .disabled(b -> s.running() || s.code.equals(s.base) || !owner.writable()).tooltip("@mlogcopilot.apply");
            }
        }).growX().padTop(6f);
    }

    private static TextArea area(String text){
        TextArea field = new TextArea("");
        field.setOnlyFontChars(false);
        field.setText(text);
        return field;
    }

    private static void renderChunkedDiff(Table details, String rawDiff){
        if(rawDiff == null || rawDiff.isEmpty()){
            details.add(tr("no-changes")).wrap().growX().minWidth(0f).left().labelAlign(Align.left).row();
            return;
        }
        String[] lines = rawDiff.split("\n", -1);
        int limit = Math.min(lines.length, MAX_RENDERED_DIFF_LINES);
        for(int start = 0; start < limit; start += DIFF_LINES_PER_CHUNK){
            int end = Math.min(limit, start + DIFF_LINES_PER_CHUNK);
            StringBuilder chunk = new StringBuilder();
            for(int i = start; i < end; i++){
                String line = lines[i];
                boolean add = line.startsWith("+"), remove = line.startsWith("-");
                if(add || remove) chunk.append(add ? "[#87e4af]" : "[#ff928b]");
                chunk.append(plain(line));
                if(add || remove) chunk.append("[]");
                if(i + 1 < end) chunk.append('\n');
            }
            Label label = details.add(chunk.toString()).wrap().growX().minWidth(0f).left().top().labelAlign(Align.left).get();
            label.setAlignment(Align.left);
            details.row();
        }
        if(lines.length > MAX_RENDERED_DIFF_LINES){
            int omitted = lines.length - MAX_RENDERED_DIFF_LINES;
            details.add("[gray]" + tr("diff-truncated").replace("{0}", String.valueOf(omitted)) + "[]")
                .wrap().growX().minWidth(0f).left().padTop(4f).row();
        }
    }

    private static void renderChunkedPlain(Table details, String rawText, int chunkLines, int maxLines){
        String text = rawText == null ? "" : rawText.replace("\r\n", "\n").replace('\r', '\n');
        String[] lines = text.split("\n", -1);
        int limit = Math.min(lines.length, maxLines);
        for(int start = 0; start < limit; start += chunkLines){
            int end = Math.min(limit, start + chunkLines);
            StringBuilder chunk = new StringBuilder();
            for(int i = start; i < end; i++){
                chunk.append(plain(lines[i]));
                if(i + 1 < end) chunk.append('\n');
            }
            Label label = details.add(chunk.toString()).wrap().growX().minWidth(0f).left().top().labelAlign(Align.left).get();
            label.setAlignment(Align.left);
            details.row();
        }
        if(lines.length > maxLines){
            int omitted = lines.length - maxLines;
            details.add("[gray]" + tr("diff-truncated").replace("{0}", String.valueOf(omitted)) + "[]")
                .wrap().growX().minWidth(0f).left().padTop(4f).row();
        }
    }
}
