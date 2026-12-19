package mlogcopilot.ui;

import arc.Events;
import arc.scene.event.Touchable;
import arc.scene.ui.layout.Table;
import mindustry.Vars;
import mindustry.game.EventType.Trigger;
import mindustry.gen.Icon;
import mindustry.logic.LogicDialog;
import mindustry.ui.Styles;

/** A launcher independent of the size and contents of the vanilla button row. */
public final class LogicEditorBridge{
    private final CopilotDialog dialog;
    private LogicDialog attached;
    private Table launcher;

    public LogicEditorBridge(CopilotDialog dialog){ this.dialog = dialog; }

    public void install(){ Events.run(Trigger.update, this::update); }

    private void update(){
        LogicDialog logic = Vars.ui == null ? null : Vars.ui.logic;
        if(attached != null && (logic != attached || !attached.isShown())){
            dialog.editorClosed(attached);
            launcher.remove();
            attached = null;
        }
        if(attached != null || logic == null || !logic.isShown()) return;
        attached = logic;
        launcher = new Table();
        launcher.name = "mlogcopilot-editor";
        launcher.setFillParent(true);
        launcher.touchable = Touchable.childrenOnly;
        launcher.top().right();
        launcher.button("Copilot", Icon.terminal, Styles.flatBordert, 22f, () -> dialog.showEditor(logic))
            .size(146f, 46f).pad(8f).tooltip("@mlogcopilot.open");
        logic.addChild(launcher);
    }
}
