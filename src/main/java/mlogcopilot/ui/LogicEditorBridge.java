package mlogcopilot.ui;

import arc.Events;
import arc.scene.Element;
import arc.scene.ui.layout.Table;
import mindustry.Vars;
import mindustry.game.EventType.Trigger;
import mindustry.gen.Icon;
import mindustry.logic.LogicDialog;
import mindustry.ui.Styles;

import java.lang.reflect.Field;

public final class LogicEditorBridge{
    private final CopilotDialog dialog;
    private Table overlay;
    private LogicDialog attached;
    private boolean panelVisible = true;

    public LogicEditorBridge(CopilotDialog dialog){
        this.dialog = dialog;
    }

    public void install(){
        Events.run(Trigger.update, this::update);
    }

    private void update(){
        if(Vars.ui == null || Vars.ui.logic == null) return;
        LogicDialog logic = Vars.ui.logic;
        if(!logic.isShown()){
            detach();
            return;
        }

        if(attached != logic){
            detach();
            attached = logic;
            panelVisible = true;
        }
        addButton(logic);
        if(panelVisible && (overlay == null || overlay.parent != logic)) createPanel(logic);
        if(overlay != null) overlay.toFront();
    }

    private void createPanel(LogicDialog logic){
        if(overlay != null) overlay.remove();
        overlay = new Table();
        overlay.name = "mlogcopilot-editor-overlay";
        overlay.setFillParent(true);
        overlay.top().right();

        Table panel = dialog.createEditorPanel(logic, this::hidePanel);
        float width = Math.min(420f, Math.max(300f, arc.Core.graphics.getWidth() * 0.30f));
        float height = Math.min(760f, Math.max(420f, arc.Core.graphics.getHeight() * 0.82f));
        overlay.add(panel).width(width).height(height).top().right().pad(8f);
        logic.addChild(overlay);
        overlay.toFront();
    }

    private void hidePanel(){
        panelVisible = false;
        if(overlay != null){
            overlay.remove();
            overlay = null;
        }
    }

    private void togglePanel(LogicDialog logic){
        panelVisible = !panelVisible;
        if(panelVisible) createPanel(logic);
        else hidePanel();
    }

    private void detach(){
        if(overlay != null){
            overlay.remove();
            overlay = null;
        }
        if(attached != null) dialog.cancelRequest();
        attached = null;
        panelVisible = true;
    }

    private void addButton(LogicDialog logic){
        try{
            Table buttons = findTableField(logic, "buttons");
            if(buttons == null || hasButton(buttons, "mlogcopilot-editor")) return;
            buttons.button(Icon.logic, Styles.logici, () -> togglePanel(logic))
                .size(52f).tooltip(panelVisible ? "@mlogcopilot.hide-panel" : "@mlogcopilot.show-panel")
                .name("mlogcopilot-editor");
            buttons.invalidateHierarchy();
        }catch(Throwable ignored){
            // The right-side panel remains available even when the native button table is wrapped.
        }
    }

    private Table findTableField(Object object, String name) throws IllegalAccessException{
        Class<?> type = object.getClass();
        while(type != null){
            try{
                Field field = type.getDeclaredField(name);
                field.setAccessible(true);
                Object value = field.get(object);
                return value instanceof Table ? (Table)value : null;
            }catch(NoSuchFieldException ignored){
                type = type.getSuperclass();
            }
        }
        return null;
    }

    private boolean hasButton(Table table, String name){
        for(Element child : table.getChildren()){
            if(name.equals(child.name)) return true;
        }
        return false;
    }
}
