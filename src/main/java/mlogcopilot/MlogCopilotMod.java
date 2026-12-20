package mlogcopilot;

import arc.Core;
import arc.Events;
import arc.util.Log;
import mindustry.game.EventType.ClientLoadEvent;
import mindustry.mod.Mod;
import mlogcopilot.mlog.MlogValidator;
import mlogcopilot.ui.CopilotDialog;
import mlogcopilot.ui.LogicEditorBridge;
import mlogcopilot.ui.MlogCopilotSettings;
import mlogcopilot.ui.ProcessorButtonBridge;

public final class MlogCopilotMod extends Mod{
    private static CopilotDialog dialog;

    public MlogCopilotMod(){
        Log.info("[MlogCopilot] loaded");
        Events.on(ClientLoadEvent.class, event -> Core.app.post(MlogCopilotMod::initClient));
    }

    private static void initClient(){
        if(dialog != null) return;
        MlogValidator.registerMainThread();
        MlogCopilotSettings.install();
        dialog = new CopilotDialog();
        new ProcessorButtonBridge(dialog).install();
        new LogicEditorBridge(dialog).install();
        Log.info("[MlogCopilot] client UI ready");
    }
}
