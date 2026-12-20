package mlogcopilot.ui;

import arc.Core;
import arc.graphics.Color;
import arc.input.KeyCode;
import arc.scene.Element;
import arc.scene.Group;
import arc.scene.event.InputEvent;
import arc.scene.event.InputListener;
import arc.scene.event.Touchable;
import arc.scene.ui.*;
import arc.scene.ui.layout.Scl;
import arc.scene.ui.layout.Table;
import arc.struct.SnapshotSeq;
import mindustry.Vars;
import mindustry.gen.Icon;
import mindustry.graphics.Pal;
import mindustry.ui.Bar;
import mindustry.ui.Styles;
import mlogcopilot.agent.PlayerQuestion;
import static mlogcopilot.ui.Session.*;

/** HUD follows the current game/editor surface without intercepting clicks outside its card. */
final class CopilotHud{
    private static final String SUGAR_MOBILE_EDITOR = "logicsugar.assist.ts.ui.TsMobileEditorDialog";
    private final CopilotDialog owner;
    private final Table layer = new Table();
    private PlayerQuestion showing;
    private Session session;
    private float w, h, topOffset;
    private boolean busy;
    private String answer = "";

    CopilotHud(CopilotDialog owner){
        this.owner = owner;
        layer.name = "mlogcopilot-hud";
        layer.setFillParent(true);
        layer.touchable = Touchable.childrenOnly;
    }

    static boolean isSugarMobileEditor(Dialog modal){
        return modal != null && SUGAR_MOBILE_EDITOR.equals(modal.getClass().getName());
    }

    static boolean isSupportedModal(Dialog modal){
        return modal == null || modal == Vars.ui.logic || modal instanceof Workbench || isSugarMobileEditor(modal);
    }

    /**
     * Walks scene root children in reverse z-order to find the topmost visible Dialog.
     * Avoids Core.scene.getDialog(), which returns null as soon as a TextField or ScrollPane
     * inside the dialog takes keyboard/scroll focus.
     */
    static Dialog topmostVisibleDialog(){
        if(Core.scene == null || Core.scene.root == null) return null;
        SnapshotSeq<Element> children = Core.scene.root.getChildren();
        for(int i = children.size - 1; i >= 0; i--){
            Element child = children.get(i);
            if(child instanceof Dialog && child.visible && ((Dialog)child).isShown()){
                return (Dialog)child;
            }
        }
        return Core.scene.getDialog();
    }

    private boolean isInputFocused(){
        if(Core.input != null && Core.input.isShowingTextInput()) return true;
        Element focus = Core.scene == null ? null : Core.scene.getKeyboardFocus();
        return focus != null && (focus == layer || focus.isDescendantOf(layer));
    }

    private static float mobileEditorTopOffset(Dialog modal){
        float inset = 82f;
        Element notice = modal.find("logicsugar-mobile-notice");
        if(notice != null && notice.visible){
            float h = notice.getHeight() > 1f ? notice.getHeight() : notice.getPrefHeight();
            inset += h / Math.max(0.01f, Scl.scl());
        }
        return inset;
    }

    void update(){
        if(Vars.ui == null || Core.scene == null) return;
        Session s = owner.state;
        if(owner.question != null && !owner.question.pending()) owner.question = null;
        PlayerQuestion pending = owner.question;
        boolean visible = pending != null || (!owner.visible() && (s.running() || s.notice) && CopilotSettings.showHud());
        if(!visible){
            if(layer.parent != null) layer.remove();
            showing = null;
            return;
        }
        Dialog modal = topmostVisibleDialog();
        Group parent = modal == null ? Vars.ui.hudGroup : modal;
        if(parent == null) return;
        if(!isSupportedModal(modal)){
            if(layer.parent != null) layer.remove();
            return;
        }
        if(layer.parent != parent){
            layer.remove();
            parent.addChild(layer);
        }else{
            SnapshotSeq<Element> siblings = parent.getChildren();
            if(siblings.size > 0 && siblings.peek() != layer){
                layer.toFront();
            }
        }
        float width = Workbench.width(), height = Workbench.height();
        float desiredTop = 0f;
        if(height >= 400f){
            if(parent == Vars.ui.logic) desiredTop = LogicEditorBridge.hudTopOffset(Vars.ui.logic);
            else if(isSugarMobileEditor(modal)) desiredTop = mobileEditorTopOffset(modal);
        }
        // Keep the active AskUser TextField alive while the user is typing or soft keyboard resizes the viewport.
        if(showing == pending && pending != null && isInputFocused()) return;
        if(session == s && showing == pending && busy == s.running() && w == width && h == height && Math.abs(topOffset - desiredTop) <= 1f) return;
        if(showing != pending) answer = "";
        session = s;
        w = width;
        h = height;
        topOffset = desiredTop;
        showing = pending;
        busy = s.running();
        layer.clearChildren();
        layer.align(arc.util.Align.right).margin(0f);
        Table card = new Table(Styles.black9);
        card.touchable = Touchable.enabled;
        card.margin(10f);
        float space = Math.max(1f, width - 18f);
        if(pending != null){
            card.background(Styles.black);
            card.image().height(3f).color(Pal.accent).growX().padBottom(8f).row();
            float cardWidth = Math.min(400f, space);
            ask(card, pending, cardWidth);
            layer.add(card).width(cardWidth).maxHeight(Math.max(1f, height - 20f)).padRight(8f);
        }else{
            if(desiredTop > 0f) layer.top().marginTop(desiredTop);
            card.table(head -> {
                head.button(Icon.terminal, Styles.cleari, owner::reopen).size(38f).tooltip("@mlogcopilot.open");
                head.label(() -> s.activeTool.isEmpty() ? s.phaseName() : s.activeTool).color(s.failed ? Pal.remove : Pal.accent).ellipsis(true).growX().minWidth(0f);
                head.label(s::elapsed).color(Color.lightGray).padLeft(4f);
                head.button(Icon.cancel, Styles.cleari, () -> {
                    if(s.running()) owner.cancelRequest();
                    else s.notice = false;
                }).size(36f).tooltip(s.running() ? "@mlogcopilot.stop" : "@close");
            }).growX().row();
            card.add(new Bar(() -> "", () -> s.failed ? Pal.remove : Pal.accent, () -> s.progress)).height(5f).growX().row();
            card.table(row -> {
                row.label(() -> s.toolCount + " " + tr("calls")).color(Color.lightGray).left().width(110f).ellipsis(true);
                row.button(s.running() ? tr("task") : tr("review"), Styles.cleart, owner::reopen)
                    .height(38f).growX().minWidth(0f).get().getLabel().setEllipsis(true);
            }).growX();
            layer.add(card).width(Math.min(334f, space)).padRight(8f);
        }
    }

    private void ask(Table card, PlayerQuestion q, float cardWidth){
        float contentWidth = Math.max(60f, cardWidth - 36f);
        float paneMaxHeight = Math.min(320f, Math.max(54f, h - 200f));
        card.add(q.external ? "AskUser   /   MCP" : "MLOG   /   " + tr("phase.waiting"))
            .color(Pal.accent).left().padBottom(6f).row();
        card.pane(Styles.smallPane, list -> {
            list.top().left();
            list.defaults().width(contentWidth).padBottom(6f);
            list.add(plain(q.question)).wrap().left().row();
            for(String option : q.options){
                TextButton b = list.button(plain(option), Styles.flatt, () -> q.answer(option))
                    .name("mlogcopilot-choice").width(contentWidth).minHeight(42f).get();
                b.margin(6f, 8f, 6f, 8f);
                b.getLabel().setWrap(true);
                b.getLabel().setAlignment(arc.util.Align.left);
                b.getLabelCell().growX().minWidth(0f).left();
                b.pack();
                list.row();
            }
        }).minHeight(0f).maxHeight(paneMaxHeight).growX().get().setScrollingDisabled(true, false);
        card.row();
        TextField field = card.field(answer, text -> answer = text).minWidth(0f).height(42f).growX().get();
        field.setMaxLength(1000);
        field.setMessageText(tr("answer"));
        Runnable submitAnswer = () -> {
            String text = field.getText().trim();
            if(!text.isEmpty()) q.answer(text);
        };
        field.addListener(new InputListener(){
            @Override public boolean keyDown(InputEvent event, KeyCode keycode){
                if(keycode == KeyCode.enter){
                    submitAnswer.run();
                    return true;
                }
                return false;
            }
        });
        card.row();
        card.table(buttons -> {
            buttons.button(tr("skip"), Styles.cleart, () -> q.dismiss("Player skipped this question. Do not ask again."))
                .height(42f).growX().get().setColor(Color.lightGray);
            buttons.button(tr("send"), Icon.ok, Styles.logict, submitAnswer).height(42f).growX()
                .disabled(b -> field.getText().trim().isEmpty());
        }).growX().padTop(4f);
    }
}
