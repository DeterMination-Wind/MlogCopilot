package mlogcopilot.ui;

import arc.Events;
import arc.scene.Element;
import arc.scene.ui.Button;
import arc.scene.ui.layout.Table;
import mindustry.Vars;
import mindustry.game.EventType.Trigger;
import mindustry.gen.Building;
import mindustry.gen.Icon;
import mindustry.ui.Styles;
import mindustry.ui.fragments.BlockConfigFragment;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;

import java.lang.reflect.Field;

public final class ProcessorButtonBridge{
    private final CopilotDialog dialog;
    private Field tableField;

    public ProcessorButtonBridge(CopilotDialog dialog){
        this.dialog = dialog;
        try{
            tableField = BlockConfigFragment.class.getDeclaredField("table");
            tableField.setAccessible(true);
        }catch(Throwable ignored){
        }
    }

    public void install(){
        Events.run(Trigger.update, this::update);
        if(tableField == null) addFallbackButton();
    }

    private void update(){
        if(tableField == null || Vars.control == null || Vars.control.input == null) return;
        try{
            BlockConfigFragment fragment = Vars.control.input.config;
            if(fragment == null) return;
            Building selected = fragment.getSelected();
            if(!(selected instanceof LogicBuild)) return;
            Table table = (Table)tableField.get(fragment);
            if(table == null || hasButton(table, "mlogcopilot-config")) return;
            Table toolbar = findToolbar(table);
            toolbar.button(Icon.terminal, Styles.cleari, () -> {
                Building cur = fragment.getSelected();
                if(cur instanceof LogicBuild) dialog.show((LogicBuild)cur);
            }).size(40f).pad(3f).tooltip("@mlogcopilot.open").name("mlogcopilot-config");
            toolbar.invalidateHierarchy();
            table.pack();
        }catch(ReflectiveOperationException | RuntimeException ignored){
            tableField = null;
            addFallbackButton();
        }
    }

    private boolean hasButton(Table table, String name){
        for(Element child : table.getChildren()){
            if(name.equals(child.name)) return true;
            if(child instanceof Table && hasButton((Table)child, name)) return true;
        }
        return false;
    }

    private Table findToolbar(Table table){
        for(Element child : table.getChildren()){
            if(!(child instanceof Table)) continue;
            Table candidate = (Table)child;
            boolean hasButton = false;
            boolean hasOther = false;
            for(Element nested : candidate.getChildren()){
                if(nested instanceof Button) hasButton = true;
                else hasOther = true;
            }
            if(hasButton && !hasOther) return candidate;
        }
        return table;
    }

    private void addFallbackButton(){
        if(Vars.ui == null || Vars.ui.hudGroup == null || Vars.ui.hudGroup.find("mlogcopilot-fallback") != null) return;
        Table hud = new Table();
        hud.name = "mlogcopilot-fallback";
        hud.setFillParent(true);
        hud.touchable = arc.scene.event.Touchable.childrenOnly;
        hud.visible(() -> Vars.control != null && Vars.control.input != null && Vars.control.input.config != null && Vars.control.input.config.getSelected() instanceof LogicBuild);
        hud.top().right();
        hud.button(Icon.logic, Styles.graySquarei, () -> {
            Building selected = Vars.control.input.config.getSelected();
            if(selected instanceof LogicBuild) dialog.show((LogicBuild)selected);
        }).size(48f).tooltip("@mlogcopilot.open");
        hud.button(Icon.settings, Styles.graySquarei, MlogCopilotSettings::open).size(48f).tooltip("@mlogcopilot.settings");
        Vars.ui.hudGroup.addChild(hud);
    }
}
