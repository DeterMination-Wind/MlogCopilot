package mlogcopilot.ui;

import arc.Core;
import arc.graphics.Color;
import arc.input.KeyCode;
import arc.scene.ui.*;
import arc.scene.ui.layout.*;
import arc.util.Align;
import mindustry.gen.Icon;
import mindustry.graphics.Pal;
import mindustry.ui.Bar;
import mindustry.ui.Styles;
import mindustry.ui.dialogs.BaseDialog;
import mlogcopilot.agent.AgentTask;
import mlogcopilot.util.TextUtil;
import static mlogcopilot.ui.Session.*;

/** Uses scene units throughout. Compact layouts share the same editor and workflow state. */
final class Workbench extends BaseDialog{
    private final CopilotDialog owner;
    private final Table frame = new Table();
    int tab;
    private int layout;
    private int column;
    private TextArea composer;
    private String diff = "";

    Workbench(CopilotDialog owner){
        super("");
        this.owner = owner;
        clearChildren();
        margin(0f);
        add(frame).grow().minSize(0f);
        addCloseListener();
        keyDown(KeyCode.enter, () -> {
            if(Core.input.ctrl() && Core.scene.getDialog() == this && !owner.state.running()) owner.start();
        });
        update(() -> {
            if(isShown() && !Core.input.isShowingTextInput() && (layout != layout(width(), height()) || column != columnWidth(width()))) rebuild();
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
        return code == null ? "" : code.replace("\r\n", "\n").replace('\r', '\n');
    }

    void select(int index){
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
            if(!narrow) head.add("MLOG  [accent]/[]  COPILOT").padRight(18f);
            head.label(() -> plain(owner.target())).color(Color.lightGray).ellipsis(true).minWidth(0f).growX().left();
            if(split) head.label(() -> plain(s.running() ? s.model : CopilotSettings.model())).ellipsis(true)
                .width(210f).labelAlign(Align.right).color(Pal.accent).padRight(16f);
            head.button("MCP", Styles.cleart, owner::mcpSettings).size(68f, 42f).tooltip("AskUser MCP");
            head.button(Icon.settings, Styles.cleari, MlogCopilotSettings::open).size(42f).tooltip("@mlogcopilot.settings");
            head.button(Icon.downOpen, Styles.cleari, this::hide).size(42f).tooltip("@mlogcopilot.minimize");
        }).growX().row();
        root.add(new Bar(() -> "", () -> s.failed ? Pal.remove : Pal.accent, () -> s.progress))
            .height(5f).growX().padBottom(low ? 3f : 9f).row();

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
            t.add(tr("task")).color(Pal.accent).left().pad(7f).row();
        }
        t.table(modes -> {
            mode(modes, s, "generate", AgentTask.GENERATE);
            mode(modes, s, "modify", AgentTask.MODIFY_SELECTION);
            mode(modes, s, "analyze", AgentTask.ANALYZE_BUG);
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
        t.add(prompt).minWidth(0f).growX().height(low ? 78f : 112f).padTop(7f).row();
        t.table(actions -> {
            if(s.running()){
                actions.button(tr("stop"), Icon.cancel, Styles.flatt, owner::cancelRequest).growX().height(44f);
            }else{
                actions.button(tr("run"), Icon.play, Styles.logict, owner::start).name("mlogcopilot-run").growX().height(44f).tooltip("Ctrl + Enter");
                actions.button(Icon.cancel, Styles.cleari, () -> { prompt.setText(""); s.prompt = ""; })
                    .size(44f).tooltip("@mlogcopilot.clear");
            }
        }).growX().padTop(5f).padBottom(6f).row();
    }

    private void feed(Table feed, Session s){
        feed.top().left();
        feed.defaults().growX().left().pad(4f);
        feed.labelWrap(() -> plain(s.status.isEmpty() ? tr("start-help") : s.status))
            .color(s.failed ? Pal.remove : Pal.accent).row();
        if(s.phase == null){
            feed.add(tr("quick")).color(Color.lightGray).padTop(12f).row();
            template(feed, "example-display", AgentTask.GENERATE);
            template(feed, "example-repair", AgentTask.MODIFY_SELECTION);
            template(feed, "example-audit", AgentTask.ANALYZE_BUG);
        }
        if(!s.report.isEmpty()){
            feed.button(tr("copy-report"), Styles.cleart, () -> Core.app.setClipboardText(s.report)).height(38f).row();
            feed.add(plain(TextUtil.limit(s.report, 24000))).wrap().row();
        }
        feed.labelWrap(() -> plain(s.plan)).color(Pal.accent).row();
        feed.labelWrap(() -> plain(s.output)).row();
        feed.labelWrap(() -> plain(s.log)).color(Color.lightGray).row();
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
            code.setMessageText(tr("code-hint"));
            code.changed(() -> { s.code = code.getText(); s.diagnostic = ""; });
            code.setDisabled(s.running());
            t.add(code).padTop(6f).minSize(0f).grow().row();
        }else{
            if(page == 2) diff = s.base.equals(s.code) ? tr("no-changes") : DiffUtil.unified(s.base, s.code);
            if(page == 3 && s.diagnostic.isEmpty() && !s.code.trim().isEmpty()) owner.check();
            String text = page == 2 ? colored(diff) : plain(s.diagnostic.isEmpty() ? tr("no-diagnostics") : s.diagnostic);
            t.pane(Styles.smallPane, details -> {
                details.top().left().margin(7f);
                details.add(text).wrap().growX().left().top().labelAlign(Align.left);
            }).grow().minSize(0f).padTop(6f).get().setScrollingDisabled(true, false);
            t.row();
        }
        t.table(actions -> {
            float size = low || narrow ? 36f : 44f;

            actions.button(Icon.copy, Styles.cleari, () -> {
                Core.app.setClipboardText(clipboardPayload(page, s.code, s.diagnostic));
                s.status = tr("copied");
            }).size(size).tooltip("@copy");
            actions.button(Icon.refresh, Styles.cleari, owner::restore)
                .disabled(b -> s.running()).size(size).tooltip("@mlogcopilot.reload");
            actions.button(Icon.undo, Styles.cleari, owner::undo)
                .disabled(b -> s.running() || s.undo == null || !owner.writable()).size(size).tooltip("@mlogcopilot.undo");
            actions.button(Icon.book, Styles.cleari, () -> { owner.check(); select(3); })
                .disabled(b -> s.running()).size(size).tooltip("@mlogcopilot.diagnostics");
            actions.button(tr("apply"), Icon.ok, Styles.logict, owner::apply).name("mlogcopilot-apply")
                .height(size).minWidth(0f).growX()
                .disabled(b -> s.running() || s.code.equals(s.base) || !owner.writable()).tooltip("@mlogcopilot.apply");
        }).growX().padTop(6f);
    }

    private static TextArea area(String text){
        TextArea field = new TextArea("");
        field.setOnlyFontChars(false);
        field.setText(text);
        return field;
    }

    private static String colored(String diff){
        StringBuilder result = new StringBuilder();
        for(String line : TextUtil.limit(diff, 38000).split("\n")){
            boolean add = line.startsWith("+"), remove = line.startsWith("-");
            if(add || remove) result.append(add ? "[#87e4af]" : "[#ff928b]");
            result.append(plain(line));
            if(add || remove) result.append("[]");
            result.append('\n');
        }
        return result.toString();
    }
}
