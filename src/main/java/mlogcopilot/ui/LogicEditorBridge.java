package mlogcopilot.ui;

import arc.Events;
import arc.scene.Element;
import arc.scene.event.Touchable;
import arc.scene.ui.layout.Scl;
import arc.scene.ui.layout.Table;
import mindustry.Vars;
import mindustry.game.EventType.Trigger;
import mindustry.gen.Icon;
import mindustry.logic.LogicDialog;
import mindustry.ui.Styles;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/** A launcher independent of the size and contents of the vanilla button row. */
public final class LogicEditorBridge{
    private final CopilotDialog dialog;
    private final Set<LogicDialog> hooked = Collections.newSetFromMap(new WeakHashMap<>());
    private LogicDialog attached;
    private Table launcher;
    private float appliedTop = -1f;
    private boolean appliedCompact;

    public LogicEditorBridge(CopilotDialog dialog){ this.dialog = dialog; }

    public void install(){ Events.run(Trigger.update, this::update); }

    private void detach(LogicDialog target){
        if(attached != target) return;
        dialog.editorClosed(attached);
        if(launcher != null) launcher.remove();
        launcher = null;
        attached = null;
        appliedTop = -1f;
    }

    private void update(){
        LogicDialog logic = Vars.ui == null ? null : Vars.ui.logic;
        if(attached != null && (logic != attached || !attached.isShown())){
            detach(attached);
        }
        if(logic == null || !logic.isShown()) return;
        if(attached == null){
            attached = logic;
            if(hooked.add(logic)){
                logic.hidden(() -> detach(logic));
            }
            launcher = new Table();
            launcher.name = "mlogcopilot-editor";
            launcher.setFillParent(true);
            launcher.touchable = Touchable.childrenOnly;
            logic.addChild(launcher);
            appliedTop = -1f;
        }
        float topInset = topOverlayInset(logic);
        boolean compact = isLogicSugar(logic) && Workbench.width() < 660f;
        if(Math.abs(topInset - appliedTop) > 1f || compact != appliedCompact || !launcher.hasChildren()){
            appliedTop = topInset;
            appliedCompact = compact;
            rebuildLauncher(logic, topInset, compact);
        }
    }

    private void rebuildLauncher(LogicDialog logic, float topInset, boolean compact){
        launcher.clearChildren();
        launcher.top().right().marginTop(topInset);
        if(compact){
            launcher.button(Icon.terminal, Styles.graySquarei, 22f, () -> dialog.showEditor(logic))
                .size(44f, 40f).pad(6f).tooltip("@mlogcopilot.open");
        }else{
            launcher.button("Copilot", Icon.terminal, Styles.flatBordert, 22f, () -> dialog.showEditor(logic))
                .size(146f, 46f).pad(8f).tooltip("@mlogcopilot.open");
        }
    }

    static boolean isLogicSugar(LogicDialog logic){
        if(logic == null) return false;
        return logic.getClass().getName().endsWith("SugarLogicDialog") || logic.find("logicsugar-ts-topbar") != null;
    }

    /** Logical (unscaled) vertical height occupied by LogicSugar's top bar and optional notice banner. */
    static float topOverlayInset(LogicDialog logic){
        if(logic == null || !isLogicSugar(logic)) return 0f;
        float scl = Math.max(0.01f, Scl.scl());
        float inset = 0f;
        Element topBar = logic.find("logicsugar-ts-topbar");
        if(topBar != null && topBar.visible){
            float h = topBar.getHeight() > 1f ? topBar.getHeight() : topBar.getPrefHeight();
            inset += h / scl;
        }
        Element notice = logic.find("logicsugar-notice-banner");
        if(notice != null && notice.visible){
            float h = notice.getHeight() > 1f ? notice.getHeight() : notice.getPrefHeight();
            inset += h / scl;
        }
        if(inset < 1f){
            inset = Workbench.width() < 660f ? 63f : 46f;
        }
        return inset;
    }

    /** Total logical height from top of LogicDialog reserved for top bars plus the Copilot launcher button. */
    static float hudTopOffset(LogicDialog logic){
        float inset = topOverlayInset(logic);
        boolean compact = isLogicSugar(logic) && Workbench.width() < 660f;
        return inset + (compact ? 54f : 62f);
    }
}
