package mlogcopilot.ui;

import arc.Core;
import mindustry.Vars;
import mindustry.gen.Icon;
import mindustry.ui.Styles;

public final class MlogCopilotSettings{
    private static boolean installed;

    private MlogCopilotSettings(){
    }

    public static void install(){
        if(installed || Vars.ui == null || Vars.ui.settings == null) return;
        installed = true;
        Vars.ui.settings.addCategory("@mlogcopilot.settings", Icon.settings, table -> {
            table.labelWrap(() -> ProviderProfiles.displayName(CopilotSettings.platform()) + "  /  " +
                CopilotSettings.model().replace("[", "[[")).width(260f).padBottom(10f).row();
            table.button("@mlogcopilot.settings", Styles.grayt, MlogCopilotSettings::open)
                .width(260f).minHeight(48f).row();
        });
    }

    /** The workbench opens this form directly without navigating the game's settings categories. */
    public static void open(){
        install();
        if(Vars.ui != null) SettingsDialog.show();
    }
}
