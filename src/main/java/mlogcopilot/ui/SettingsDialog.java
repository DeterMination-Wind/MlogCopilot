package mlogcopilot.ui;

import arc.Core;
import arc.graphics.Color;
import arc.scene.ui.CheckBox;
import arc.scene.ui.Label;
import arc.scene.ui.Slider;
import arc.scene.ui.TextButton;
import arc.scene.ui.TextArea;
import arc.scene.ui.TextField;
import arc.scene.ui.layout.Scl;
import arc.scene.ui.layout.Table;
import mindustry.gen.Icon;
import mindustry.graphics.Pal;
import mindustry.ui.Styles;
import mindustry.ui.dialogs.BaseDialog;
import mlogcopilot.agent.AgentLimits;
import mlogcopilot.knowledge.KnowledgePack;
import mlogcopilot.knowledge.KnowledgeRepository;
import mlogcopilot.llm.LlmProvider;
import mlogcopilot.llm.LlmRequest;
import mlogcopilot.llm.ModelLimits;
import mlogcopilot.mlog.SugarBridge;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/** Edits a draft. Closing or changing the screen size never writes a partial configuration. */
public final class SettingsDialog{
    private final BaseDialog dialog = new BaseDialog("@mlogcopilot.settings");
    private final Table body = new Table(), connection = panel(), agent = panel(), knowledge = panel();
    private final Set<String> selectedPacks = new LinkedHashSet<>(CopilotSettings.enabledKnowledgePacks(SugarBridge.isAvailable()));
    private Label knowledgeSummary;
    private final TextField endpoint = new TextField(CopilotSettings.endpoint());
    private final TextField model = new TextField(CopilotSettings.model());
    private final TextField token = new TextField(CopilotSettings.apiKey());
    private final Label feedback = new Label("");
    private final AgentLimits limits = CopilotSettings.limits();

    private String platform = CopilotSettings.platform(), protocol = CopilotSettings.provider();
    private String keyEndpoint = endpoint.getText();
    private String effort = CopilotSettings.reasoningEffort();
    private TextButton profile;
    private CheckBox remember, thinking, stream, hud;
    private Slider temperature, tools, repairs, timeout;
    private TextField tokensField;
    private AtomicBoolean probe;
    private boolean wide;

    // Deferred probe metadata: persisted only when user clicks Save.
    private String pendingDetectedEndpoint = "";
    private String pendingDetectedModel = "";
    private int pendingDetectedContextWindow = 0;

    private static BaseDialog activeDialog;

    public static void show(){
        if(activeDialog != null && activeDialog.isShown()){
            activeDialog.toFront();
            return;
        }
        SettingsDialog instance = new SettingsDialog();
        activeDialog = instance.dialog;
        instance.dialog.hidden(() -> {
            if(activeDialog == instance.dialog) activeDialog = null;
        });
        instance.dialog.show();
    }

    private SettingsDialog(){
        buildConnection();
        buildAgent();
        buildKnowledge();
        dialog.cont.pane(Styles.smallPane, body).grow().minSize(0).maxWidth(920f).get().setScrollingDisabled(true, false);
        dialog.resized(true, this::layout);
        dialog.buttons.add(feedback).wrap().growX().minWidth(0).maxWidth(800f).colspan(2).row();
        dialog.buttons.button("@mlogcopilot.cancel", Styles.grayt, dialog::hide)
            .growX().minWidth(0).maxWidth(200).height(46).right();
        dialog.buttons.button("@mlogcopilot.setup.save", Styles.flatBordert, this::save)
            .growX().minWidth(0).maxWidth(200).height(46).left();
        dialog.addCloseListener();
        dialog.hidden(this::cancelProbe);
        edited();
    }

    private static Table panel(){
        Table table = new Table(Styles.grayPanel);
        table.top().left().margin(14f);
        table.defaults().growX().minWidth(0).padBottom(5f);
        return table;
    }

    private void layout(){
        // Reparent the cards only. This preserves text fields and in-flight connection tests on rotation.
        boolean next = Core.scene.root.getWidth() / Scl.scl() >= 740;
        if(next == wide && body.hasChildren()) return;
        wide = next;
        body.clearChildren();
        body.top();
        body.add(connection).top().growX().minWidth(0).maxWidth(wide ? 450f : 520f).uniformX().pad(4);
        if(!wide) body.row();
        body.add(agent).top().growX().minWidth(0).maxWidth(wide ? 450f : 520f).uniformX().pad(4);
        body.row();
        buildKnowledge();
        body.add(knowledge).top().growX().minWidth(0).maxWidth(wide ? 908f : 520f).colspan(wide ? 2 : 1).pad(4);
    }

    private void buildConnection(){
        heading(connection, "connection");
        profile = connection.button(ProviderProfiles.displayName(platform), Styles.flatBordert, this::chooseProfile)
            .minHeight(46).get();
        connection.row();
        Table protocols = connection.table().get();
        connection.row();
        protocolButton(protocols, "Chat", "compatible");
        protocolButton(protocols, "Responses", "responses");

        field(connection, "endpoint", endpoint);
        endpoint.changed(this::endpointChanged);
        hint(connection, "endpoint-help");
        field(connection, "model", model);
        model.changed(this::edited);
        token.setPasswordCharacter('*');
        token.setPasswordMode(true);
        connection.add("@mlogcopilot.api-key").left().padTop(6).row();
        Table credentials = connection.table().get();
        connection.row();
        credentials.add(token).growX().minWidth(0).height(44);
        credentials.button(Icon.trash, Styles.cleari, this::forgetKey).size(44).tooltip("@mlogcopilot.setup.forget");
        token.changed(() -> {
            keyEndpoint = endpoint.getText();
            edited();
        });
        remember = toggle(connection, "@mlogcopilot.save-key", CopilotSettings.rememberKey());
        hint(connection, "key-help");
        stream = toggle(connection, "@mlogcopilot.setup.streaming", CopilotSettings.streaming());
        connection.button("@mlogcopilot.setup.test", Styles.flatBordert, this::testConnection)
            .minHeight(46).disabled(b -> probe != null).padTop(8).row();
        hint(connection, "test-help");
    }

    private void protocolButton(Table row, String label, String id){
        row.button(label, Styles.flatTogglet, () -> {
            protocol = id;
            endpoint.setText(CopilotSettings.switchProtocol(endpoint.getText().trim(), id));
            edited();
        }).height(44).growX().uniformX().minWidth(0).checked(b -> id.equals(protocol));
    }

    private void chooseProfile(){
        BaseDialog menu = new BaseDialog("@mlogcopilot.choose-platform");
        menu.cont.pane(Styles.smallPane, list -> {
            list.top();
            for(ProviderProfiles.Profile item : ProviderProfiles.all()){
                list.button(ProviderProfiles.displayName(item.id), Styles.flatTogglet, () -> {
                    platform = item.id;
                    profile.setText(ProviderProfiles.displayName(platform));
                    if(item.hasDefaults()){
                        protocol = item.provider;
                        endpoint.setText(item.endpoint);
                        model.setText(item.model);
                        endpointChanged();
                    }
                    edited();
                    menu.hide();
                }).checked(b -> platform.equals(item.id)).minWidth(0).growX().minHeight(48).row();
            }
        }).grow().maxWidth(440).minSize(0).get().setScrollingDisabled(true, false);
        menu.buttons.button("@back", Styles.grayt, menu::hide).growX().maxWidth(180).height(46);
        menu.addCloseListener();
        menu.show();
    }

    private void forgetKey(){
        token.setText("");
        remember.setChecked(false);
        edited();
    }

    private void endpointChanged(){
        String value = endpoint.getText().trim();
        if(!token.getText().isEmpty() && !CopilotSettings.sameOrigin(keyEndpoint, value)) forgetKey();
        protocol = CopilotSettings.inferProtocol(value, protocol);
        edited();
    }

    private void buildAgent(){
        heading(agent, "workflow");
        hud = toggle(agent, "@mlogcopilot.setup.hud", CopilotSettings.showHud());
        hint(agent, "hud-help");
        tools = slider("max-tool-rounds", 1, 100, 1, limits.maxToolRounds);
        repairs = slider("max-repair-attempts", 0, 50, 1, limits.maxRepairAttempts);
        timeout = slider("setup.timeout", 10, 600, 10, CopilotSettings.timeoutSeconds());
        agent.add("@mlogcopilot.max-output-tokens").left().padTop(4).row();
        tokensField = new TextField(CopilotSettings.maxOutputTokens() <= 0 ? "" : String.valueOf(CopilotSettings.maxOutputTokens()));
        tokensField.setMessageText(Core.bundle != null ? Core.bundle.get("mlogcopilot.max-output-hint", "Auto (0 or empty) / up to 1048576") : "Auto (0 or empty) / up to 1048576");
        tokensField.setFilter(TextField.TextFieldFilter.digitsOnly);
        tokensField.changed(this::edited);
        agent.add(tokensField).height(44).row();
        Table tokenPresets = agent.table().get();
        agent.row();
        tokenPresetButton(tokenPresets, "@mlogcopilot.max-output-auto", 0);
        tokenPresetButton(tokenPresets, "16K", 16384);
        tokenPresetButton(tokenPresets, "64K", 65536);
        tokenPresetButton(tokenPresets, "128K", 131072);
        tokenPresetButton(tokenPresets, "1M", 1048576);
        temperature = slider("temperature", -1, 20, 1, CopilotSettings.temperatureTenths());
        thinking = toggle(agent, "@mlogcopilot.thinking-enabled", CopilotSettings.thinkingEnabled());
        agent.add("@mlogcopilot.reasoning-effort").left().row();
        Table choices = agent.table().get();
        agent.row();
        for(String id : new String[]{"auto", "low", "medium", "high"}){
            choices.button("@mlogcopilot.reasoning-" + id, Styles.flatTogglet, () -> {
                effort = id;
                edited();
            }).growX().minWidth(0).uniformX().minHeight(44).checked(b -> effort.equals(id))
                .disabled(b -> !thinking.isChecked());
        }
        agent.labelWrap("@mlogcopilot.reasoning-help").color(Color.lightGray).row();
        agent.button("@mlogcopilot.setup.reset", Styles.grayt, () -> {
            tools.setValue(AgentLimits.DEFAULT_TOOL_ROUNDS);
            repairs.setValue(AgentLimits.DEFAULT_REPAIR_ATTEMPTS);
            timeout.setValue(120);
            tokensField.setText("");
            temperature.setValue(-1);
            edited();
        }).minHeight(44).row();
    }

    private void tokenPresetButton(Table row, String label, int value){
        row.button(label, Styles.flatTogglet, () -> {
            tokensField.setText(value <= 0 ? "" : String.valueOf(value));
            edited();
        }).height(36).growX().uniformX().minWidth(0).pad(1f)
            .checked(b -> parseMaxOutputTokens() == value);
    }

    private int parseMaxOutputTokens(){
        if(tokensField == null) return 0;
        String raw = tokensField.getText().trim();
        if(raw.isEmpty()) return 0;
        try{
            long parsed = Long.parseLong(raw);
            if(parsed <= 0) return 0;
            return (int)Math.min(ModelLimits.MAX_MANUAL_OUTPUT_TOKENS, parsed);
        }catch(NumberFormatException ignored){
            return ModelLimits.MAX_MANUAL_OUTPUT_TOKENS;
        }
    }

    private void buildKnowledge(){
        knowledge.clearChildren();
        heading(knowledge, "knowledge");
        knowledgeSummary = knowledge.add("").color(Pal.accent).left().wrap().growX().minWidth(0).padBottom(6f).get();
        knowledge.row();
        if(SugarBridge.isAvailable()){
            knowledge.labelWrap("@mlogcopilot.kb.sugar-detected").color(Color.valueOf("81c784")).row();
        }
        KnowledgeRepository repo = KnowledgeRepository.getDefault();
        for(KnowledgePack pack : repo.packs()){
            String title = Core.bundle != null ? Core.bundle.get(pack.titleKey, pack.fallbackTitle) : pack.fallbackTitle;
            String desc = Core.bundle != null ? Core.bundle.get(pack.descKey, pack.fallbackDesc) : pack.fallbackDesc;
            int tokens = pack.estimatedIndexTokens(false);
            String label = title + " (" + pack.entries.size() + " | ~" + tokens + " tok)";
            CheckBox box = new CheckBox(label);
            box.setChecked(selectedPacks.contains(pack.id));
            box.getLabelCell().growX().minWidth(0).wrap();
            box.changed(() -> {
                if(box.isChecked()) selectedPacks.add(pack.id);
                else selectedPacks.remove(pack.id);
                updateKnowledgeSummary();
                edited();
            });
            knowledge.add(box).growX().minWidth(0).minHeight(38).left().row();
            knowledge.labelWrap(desc).color(Color.lightGray).padLeft(24f).padBottom(6f).row();
        }
        Table actions = knowledge.table().padTop(6f).get();
        knowledge.row();
        actions.defaults().height(42f).growX().minWidth(0).pad(2f);
        actions.button("@mlogcopilot.kb.refresh", Styles.grayt, () -> {
            KnowledgeRepository.getDefault().reload();
            buildKnowledge();
        });
        if(!wide) actions.row();
        actions.button("@mlogcopilot.kb.import", Styles.flatBordert, this::showImportDialog);
        if(!wide) actions.row();
        actions.button("@mlogcopilot.kb.reset", Styles.grayt, () -> {
            selectedPacks.clear();
            selectedPacks.addAll(KnowledgeRepository.getDefault().defaultEnabledPackIds(SugarBridge.isAvailable()));
            buildKnowledge();
            edited();
        });
        updateKnowledgeSummary();
    }

    private void updateKnowledgeSummary(){
        if(knowledgeSummary == null) return;
        KnowledgeRepository repo = KnowledgeRepository.getDefault();
        int activeCount = 0;
        for(KnowledgePack pack : repo.packs()){
            if(selectedPacks.contains(pack.id) && !pack.entries.isEmpty()) activeCount++;
        }
        int total = repo.estimateTotalIndexTokens(selectedPacks, false);
        String template = Core.bundle != null
            ? Core.bundle.get("mlogcopilot.kb.summary", "Enabled packs: {0} | Estimated index: ~{1} tokens")
            : "Enabled packs: {0} | Estimated index: ~{1} tokens";
        knowledgeSummary.setText(template.replace("{0}", String.valueOf(activeCount)).replace("{1}", String.valueOf(total)));
    }

    private void showImportDialog(){
        BaseDialog modal = new BaseDialog("@mlogcopilot.kb.import-title");
        TextField nameField = new TextField("my-guide.md");
        TextArea contentArea = new TextArea("");
        Label status = new Label("");
        modal.cont.pane(Styles.smallPane, t -> {
            t.defaults().growX().minWidth(0).pad(4f);
            t.add("@mlogcopilot.kb.import-name").left().row();
            t.add(nameField).height(44f).row();
            t.add("@mlogcopilot.kb.import-content").left().row();
            t.add(contentArea).height(240f).row();
            t.add(status).color(Pal.remove).wrap().row();
        }).grow().maxWidth(600f).minSize(0).get().setScrollingDisabled(true, false);
        modal.buttons.defaults().growX().minWidth(0).maxWidth(180f).height(46f);
        modal.buttons.button("@mlogcopilot.cancel", Styles.grayt, modal::hide);
        modal.buttons.button("@mlogcopilot.setup.save", Styles.flatBordert, () -> {
            String err = CopilotSettings.importCustomKnowledge(nameField.getText(), contentArea.getText());
            if(!err.isEmpty()){
                status.setText(err);
                return;
            }
            selectedPacks.add(KnowledgeRepository.PACK_CUSTOM_LOCAL);
            modal.hide();
            buildKnowledge();
            edited();
        });
        modal.addCloseListener();
        modal.show();
    }

    private static void heading(Table table, String key){
        table.add("@mlogcopilot.setup." + key, Styles.outlineLabel).color(Pal.accent).left().padBottom(10f).row();
    }

    private static void field(Table table, String key, TextField input){
        table.add("@mlogcopilot." + key).left().padTop(6).row();
        table.add(input).height(44).row();
    }

    private static void hint(Table table, String key){
        table.labelWrap("@mlogcopilot.setup." + key).color(Color.lightGray).row();
    }

    private CheckBox toggle(Table table, String name, boolean state){
        CheckBox box = new CheckBox(name);
        box.setChecked(state);
        box.getLabelCell().growX().minWidth(0).wrap();
        box.changed(this::edited);
        table.add(box).minHeight(40).left().row();
        return box;
    }

    private Slider slider(String key, int min, int max, int step, int value){
        Table row = agent.table().padTop(4).get();
        agent.row();
        row.labelWrap("@mlogcopilot." + key).growX().minWidth(0);
        Slider slider = agent.slider(min, max, step, value, v -> edited()).height(34).get();
        agent.row();
        row.label(() -> {
            int v = (int)slider.getValue();
            if("temperature".equals(key)) return v < 0 ? "@mlogcopilot.temperature-auto" : String.valueOf(v / 10f);
            if("setup.timeout".equals(key)) return v + "s";
            return String.valueOf(v);
        }).color(Pal.accent).right().padLeft(8f);
        return slider;
    }

    private void edited(){
        cancelProbe();
        String error = validation();
        feedback.setColor(error.isEmpty() ? Color.lightGray : Pal.remove);
        feedback.setText(error);
    }

    private String validation(){
        return CopilotSettings.configurationError(endpoint.getText(), model.getText(), protocol, token.getText());
    }

    private void save(){
        edited();
        if(!validation().isEmpty()) return;
        String ep = endpoint.getText().trim();
        String mdl = model.getText().trim();
        CopilotSettings.save(platform, ep, mdl, token.getText().trim(),
            remember.isChecked(), (int)tools.getValue(), (int)repairs.getValue());
        CopilotSettings.saveOptions(hud.isChecked(), stream.isChecked(), (int)timeout.getValue(), protocol);
        CopilotSettings.saveMaxOutputTokens(parseMaxOutputTokens());
        CopilotSettings.saveTemperatureTenths((int)temperature.getValue());
        CopilotSettings.setThinkingEnabled(thinking.isChecked());
        CopilotSettings.setReasoningEffort(effort);
        CopilotSettings.saveKnowledgePacks(selectedPacks);
        if(pendingDetectedContextWindow >= ModelLimits.MIN_CONTEXT_WINDOW
            && ep.equals(pendingDetectedEndpoint) && mdl.equalsIgnoreCase(pendingDetectedModel)){
            CopilotSettings.saveDetectedContextWindow(ep, mdl, pendingDetectedContextWindow);
        }
        CopilotSettings.flush();
        dialog.hide();
    }

    private void cancelProbe(){
        if(probe != null) probe.set(true);
        probe = null;
    }

    private void testConnection(){
        if(probe != null || !validation().isEmpty()) return;
        AtomicBoolean cancelled = probe = new AtomicBoolean();
        LlmProvider provider = ProviderFactory.create(platform, protocol);
        LlmRequest request = LlmRequest.builder()
            .model(model.getText().trim()).endpoint(endpoint.getText().trim()).apiKey(token.getText().trim())
            .streaming(stream.isChecked()).cancelled(cancelled).maxOutputTokens(32)
            .timeoutMillis(Math.min(30000L, (long)timeout.getValue() * 1000L))
            .thinkingEnabled(false).reasoningEffort("auto")
            .temperature(temperature.getValue() < 0 ? null : temperature.getValue() / 10d)
            .userPrompt("Reply with OK.").build();
        feedback.setColor(Pal.accent);
        feedback.setText("@mlogcopilot.setup.testing");
        Thread worker = new Thread(() -> {
            long start = System.nanoTime();
            ProviderProbe.Outcome outcome = ProviderProbe.runDetailed(provider, request);
            String error = outcome.key;
            long elapsed = (System.nanoTime() - start) / 1000000L;
            if(cancelled.get()) return;
            ModelLimits.ProbeResult detected = error.isEmpty()
                ? ModelLimits.detect(request.endpoint, request.apiKey, request.model, 5000)
                : null;
            if(cancelled.get()) return;
            Core.app.post(() -> {
                if(probe != cancelled) return;
                probe = null;
                feedback.setColor(error.isEmpty() ? Pal.accent : Pal.remove);
                if(!error.isEmpty()){
                    String errText = Core.bundle.get("mlogcopilot.setup." + error, error);
                    if(outcome.httpStatus > 0) errText += " · HTTP " + outcome.httpStatus;
                    feedback.setText(errText);
                }else{
                    String msg = Core.bundle.get("mlogcopilot.setup.test-ok") + " · " + elapsed + " ms";
                    if(detected != null){
                        if(detected.contextLength >= ModelLimits.MIN_CONTEXT_WINDOW){
                            pendingDetectedEndpoint = request.endpoint;
                            pendingDetectedModel = request.model;
                            pendingDetectedContextWindow = detected.contextLength;
                        }
                        if(detected.hasLimit()){
                            String limitLabel = Core.bundle.get("mlogcopilot.setup.detected-max-output", "Max output: {0}");
                            msg += " · " + limitLabel.replace("{0}", String.valueOf(detected.maxOutputTokens));
                            if(detected.contextLength > 0){
                                msg += " / ctx " + (detected.contextLength / 1000) + "k";
                            }
                            int curTokens = parseMaxOutputTokens();
                            // Clamp downward if manual setting exceeds probed model cap; never silently overwrite Auto (0).
                            if(curTokens > 0 && curTokens > detected.maxOutputTokens){
                                tokensField.setText(String.valueOf(Math.min(ModelLimits.MAX_MANUAL_OUTPUT_TOKENS, detected.maxOutputTokens)));
                            }
                        }else if(detected.contextLength > 0){
                            msg += " · ctx " + (detected.contextLength / 1000) + "k";
                        }
                    }
                    feedback.setText(msg);
                }
            });
        }, "MlogCopilot-probe");
        worker.setDaemon(true);
        worker.start();
    }
}
