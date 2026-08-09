package mlogcopilot.ui;

import arc.Core;
import arc.scene.ui.TextButton;
import arc.scene.ui.TextField;
import arc.scene.ui.layout.Table;
import arc.scene.ui.layout.Scl;
import mindustry.Vars;
import mindustry.gen.Icon;
import mindustry.ui.Styles;
import mindustry.ui.dialogs.BaseDialog;
import mindustry.ui.dialogs.SettingsMenuDialog;
import mlogcopilot.agent.AgentLimits;

public final class MlogCopilotSettings{
    private static boolean installed;
    private static TextButton platformButton;
    private static TextButton reasoningButton;
    private static TextField apiKeyField;

    private MlogCopilotSettings(){
    }

    public static void install(){
        if(installed || Vars.ui == null || Vars.ui.settings == null) return;
        installed = true;
        Vars.ui.settings.addCategory("@mlogcopilot.settings", Icon.settings, MlogCopilotSettings::build);
    }

    public static void open(){
        install();
        if(Vars.ui != null && Vars.ui.settings != null) Vars.ui.settings.show();
    }

    private static void build(SettingsMenuDialog.SettingsTable table){
        table.pref(new PlatformSetting());
        table.pref(new ApiKeySetting());
        table.checkPref(CopilotSettings.KEY_REMEMBER_KEY, false, value -> {
            CopilotSettings.setRememberKey(value, apiKeyField == null ? CopilotSettings.apiKey() : apiKeyField.getText());
        });
        table.textPref(CopilotSettings.KEY_ENDPOINT, CopilotSettings.endpoint(), CopilotSettings::setEndpoint);
        table.textPref(CopilotSettings.KEY_MODEL, CopilotSettings.model(), CopilotSettings::setModel);
        table.checkPref(CopilotSettings.KEY_THINKING_ENABLED, true, CopilotSettings::setThinkingEnabled);
        table.pref(new ReasoningSetting());
        table.sliderPref(CopilotSettings.KEY_MAX_OUTPUT_TOKENS, 4096, 256, 16384, 256, value -> value + " tokens", CopilotSettings::saveMaxOutputTokens);
        table.sliderPref(CopilotSettings.KEY_TEMPERATURE, -1, -1, 20, 1, MlogCopilotSettings::temperatureLabel, CopilotSettings::saveTemperatureTenths);
        table.sliderPref(CopilotSettings.KEY_MAX_TOOLS, AgentLimits.DEFAULT_TOOL_ROUNDS, 1, 100, 1, value -> value + "", value -> CopilotSettings.saveLimits(value, CopilotSettings.limits().maxRepairAttempts));
        table.sliderPref(CopilotSettings.KEY_MAX_REPAIRS, AgentLimits.DEFAULT_REPAIR_ATTEMPTS, 0, 50, 1, value -> value + "", value -> CopilotSettings.saveLimits(CopilotSettings.limits().maxToolRounds, value));
    }

    private static String temperatureLabel(int value){
        if(value < 0) return localized("mlogcopilot.temperature-auto", "Auto");
        return (value / 10f) + "";
    }

    private static String reasoningLabel(){
        return localized("mlogcopilot.reasoning-" + CopilotSettings.reasoningEffort(), CopilotSettings.reasoningEffort());
    }

    private static String localized(String key, String fallback){
        return Core.bundle == null ? fallback : Core.bundle.get(key, fallback);
    }

    private static void refreshPlatform(){
        if(platformButton != null) platformButton.setText(ProviderProfiles.displayName(CopilotSettings.platform()));
    }

    private static void refreshReasoning(){
        if(reasoningButton != null) reasoningButton.setText(reasoningLabel());
    }

    private static void showPlatformPicker(){
        final BaseDialog picker = new BaseDialog("@mlogcopilot.choose-platform");
        picker.cont.defaults().growX();
        for(ProviderProfiles.Profile profile : ProviderProfiles.all()){
            picker.cont.button(ProviderProfiles.displayName(profile.id), Styles.grayt, () -> {
                CopilotSettings.selectPlatform(profile.id);
                refreshPlatform();
                picker.hide();
            }).height(50f).row();
        }
        picker.addCloseButton();
        picker.show();
    }

    private static void showReasoningPicker(){
        final BaseDialog picker = new BaseDialog("@mlogcopilot.choose-reasoning-effort");
        picker.cont.defaults().growX();
        for(String effort : new String[]{"auto", "low", "medium", "high"}){
            final String value = effort;
            picker.cont.button(localized("mlogcopilot.reasoning-" + value, value), Styles.grayt, () -> {
                CopilotSettings.setReasoningEffort(value);
                refreshReasoning();
                picker.hide();
            }).height(50f).row();
        }
        picker.addCloseButton();
        picker.show();
    }

    private static abstract class CopilotSetting extends SettingsMenuDialog.SettingsTable.Setting{
        CopilotSetting(String name){
            super(name);
        }

        protected float settingWidth(){
            return Math.min(500f, Core.graphics.getWidth() / 1.2f / Scl.scl(1f));
        }
    }

    private static final class PlatformSetting extends CopilotSetting{
        PlatformSetting(){
            super(CopilotSettings.KEY_PLATFORM);
        }

        @Override
        public void add(SettingsMenuDialog.SettingsTable table){
            platformButton = new TextButton(ProviderProfiles.displayName(CopilotSettings.platform()), Styles.grayt);
            platformButton.clicked(MlogCopilotSettings::showPlatformPicker);
            table.add(platformButton).minWidth(settingWidth()).fillX().height(45f).left().padTop(7f).get();
            table.row();
            table.add("@mlogcopilot.platform-help", Styles.outlineLabel).wrap().growX().padBottom(5f).row();
        }
    }

    private static final class ApiKeySetting extends CopilotSetting{
        ApiKeySetting(){
            super(CopilotSettings.KEY_API_KEY);
        }

        @Override
        public void add(SettingsMenuDialog.SettingsTable table){
            apiKeyField = new TextField(CopilotSettings.apiKey());
            apiKeyField.setPasswordMode(true);
            apiKeyField.changed(() -> CopilotSettings.setApiKey(apiKeyField.getText()));
            Table row = table.table().left().padTop(3f).get();
            row.add(apiKeyField).growX();
            row.add(title, Styles.outlineLabel).padLeft(8f);
            table.row();
            table.add("@mlogcopilot.byok-help", Styles.outlineLabel).wrap().growX().row();
        }
    }

    private static final class ReasoningSetting extends CopilotSetting{
        ReasoningSetting(){
            super(CopilotSettings.KEY_REASONING_EFFORT);
        }

        @Override
        public void add(SettingsMenuDialog.SettingsTable table){
            reasoningButton = new TextButton(reasoningLabel(), Styles.grayt);
            reasoningButton.clicked(MlogCopilotSettings::showReasoningPicker);
            table.add(reasoningButton).minWidth(settingWidth()).fillX().height(45f).left().padTop(7f).get();
            table.row();
            table.add("@mlogcopilot.reasoning-help", Styles.outlineLabel).wrap().growX().row();
        }
    }
}
