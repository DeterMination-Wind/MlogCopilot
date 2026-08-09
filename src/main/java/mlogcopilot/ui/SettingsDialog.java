package mlogcopilot.ui;

/** Compatibility entry point for older HUD integrations. */
public final class SettingsDialog{
    private SettingsDialog(){
    }

    public static void show(){
        MlogCopilotSettings.open();
    }
}
