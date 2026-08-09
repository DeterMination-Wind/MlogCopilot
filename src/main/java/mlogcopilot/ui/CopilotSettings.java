package mlogcopilot.ui;

import arc.Core;
import mlogcopilot.agent.AgentLimits;

public final class CopilotSettings{
    public static final String KEY_PROVIDER = "mlogcopilot.provider";
    public static final String KEY_PLATFORM = "mlogcopilot.platform";
    public static final String KEY_ENDPOINT = "mlogcopilot.endpoint";
    public static final String KEY_MODEL = "mlogcopilot.model";
    public static final String KEY_API_KEY = "mlogcopilot.api-key";
    public static final String KEY_REMEMBER_KEY = "mlogcopilot.remember-key";
    public static final String KEY_MAX_TOOLS = "mlogcopilot.max-tool-rounds";
    public static final String KEY_MAX_REPAIRS = "mlogcopilot.max-repair-attempts";
    public static final String KEY_MAX_OUTPUT_TOKENS = "mlogcopilot.max-output-tokens";
    public static final String KEY_TEMPERATURE = "mlogcopilot.temperature-tenths";
    public static final String KEY_THINKING_ENABLED = "mlogcopilot.thinking-enabled";
    public static final String KEY_REASONING_EFFORT = "mlogcopilot.reasoning-effort";

    private static String sessionApiKey = "";

    private CopilotSettings(){
    }

    public static String platform(){
        String configured = getString(KEY_PLATFORM, "");
        if(configured.length() > 0 && ProviderProfiles.find(configured) != null) return configured;

        ProviderProfiles.Profile endpointProfile = ProviderProfiles.byEndpoint(getString(KEY_ENDPOINT, ""));
        if(endpointProfile != null) return endpointProfile.id;
        return getString(KEY_ENDPOINT, "").trim().length() == 0 ? ProviderProfiles.DEFAULT_ID : "custom";
    }

    public static String provider(){
        ProviderProfiles.Profile profile = ProviderProfiles.find(platform());
        if(profile != null && (Core.settings == null || !Core.settings.has(KEY_PLATFORM))) return profile.provider;
        return getString(KEY_PROVIDER, profile == null ? "compatible" : profile.provider);
    }

    public static String endpoint(){
        String configured = getString(KEY_ENDPOINT, "").trim();
        if(configured.length() > 0) return configured;
        ProviderProfiles.Profile profile = ProviderProfiles.find(platform());
        return profile == null ? "" : profile.endpoint;
    }

    public static String model(){
        String configured = getString(KEY_MODEL, "").trim();
        if(configured.length() > 0) return configured;
        ProviderProfiles.Profile profile = ProviderProfiles.find(platform());
        return profile == null ? "" : profile.model;
    }

    public static String apiKey(){
        if(rememberKey()){
            String saved = getString(KEY_API_KEY, "");
            return saved.length() > 0 ? saved : sessionApiKey;
        }
        return sessionApiKey;
    }

    public static boolean rememberKey(){
        return Core.settings != null && Core.settings.getBool(KEY_REMEMBER_KEY, false);
    }

    public static void save(String platform, String endpoint, String model, String apiKey, boolean remember, int maxTools, int maxRepairs){
        sessionApiKey = apiKey == null ? "" : apiKey;
        if(Core.settings == null) return;
        ProviderProfiles.Profile profile = ProviderProfiles.find(platform);
        if(profile == null) profile = ProviderProfiles.find("custom");
        Core.settings.put(KEY_PLATFORM, profile.id);
        Core.settings.put(KEY_PROVIDER, profile.provider);
        Core.settings.put(KEY_ENDPOINT, endpoint == null ? "" : endpoint);
        Core.settings.put(KEY_MODEL, model == null ? "" : model);
        setRememberKey(remember, sessionApiKey);
        Core.settings.put(KEY_MAX_TOOLS, clamp(maxTools, 1, 100));
        Core.settings.put(KEY_MAX_REPAIRS, clamp(maxRepairs, 0, 50));
    }

    public static void selectPlatform(String id){
        ProviderProfiles.Profile profile = ProviderProfiles.find(id);
        if(profile == null || Core.settings == null) return;

        Core.settings.put(KEY_PLATFORM, profile.id);
        Core.settings.put(KEY_PROVIDER, profile.provider);
        if(profile.hasDefaults()){
            Core.settings.put(KEY_ENDPOINT, profile.endpoint);
            Core.settings.put(KEY_MODEL, profile.model);
        }
    }

    public static void applyPlatformDefaults(){
        selectPlatform(platform());
    }

    public static void setEndpoint(String endpoint){
        if(Core.settings != null) Core.settings.put(KEY_ENDPOINT, endpoint == null ? "" : endpoint.trim());
    }

    public static void setModel(String model){
        if(Core.settings != null) Core.settings.put(KEY_MODEL, model == null ? "" : model.trim());
    }

    public static void setApiKey(String apiKey){
        sessionApiKey = apiKey == null ? "" : apiKey;
        if(Core.settings != null){
            Core.settings.put(KEY_API_KEY, rememberKey() ? sessionApiKey : "");
        }
    }

    public static void setRememberKey(boolean remember, String apiKey){
        sessionApiKey = apiKey == null ? sessionApiKey : apiKey;
        if(Core.settings == null) return;
        Core.settings.put(KEY_REMEMBER_KEY, remember);
        Core.settings.put(KEY_API_KEY, remember ? sessionApiKey : "");
    }

    public static void saveLimits(int maxTools, int maxRepairs){
        if(Core.settings == null) return;
        Core.settings.put(KEY_MAX_TOOLS, clamp(maxTools, 1, 100));
        Core.settings.put(KEY_MAX_REPAIRS, clamp(maxRepairs, 0, 50));
    }

    public static int maxOutputTokens(){
        return Core.settings == null ? 4096 : clamp(Core.settings.getInt(KEY_MAX_OUTPUT_TOKENS, 4096), 256, 16384);
    }

    public static void saveMaxOutputTokens(int value){
        if(Core.settings != null) Core.settings.put(KEY_MAX_OUTPUT_TOKENS, clamp(value, 256, 16384));
    }

    public static int temperatureTenths(){
        return Core.settings == null ? -1 : clamp(Core.settings.getInt(KEY_TEMPERATURE, -1), -1, 20);
    }

    public static Double temperature(){
        int value = temperatureTenths();
        return value < 0 ? null : value / 10d;
    }

    public static void saveTemperatureTenths(int value){
        if(Core.settings != null) Core.settings.put(KEY_TEMPERATURE, clamp(value, -1, 20));
    }

    public static boolean thinkingEnabled(){
        return Core.settings == null || Core.settings.getBool(KEY_THINKING_ENABLED, true);
    }

    public static void setThinkingEnabled(boolean value){
        if(Core.settings != null) Core.settings.put(KEY_THINKING_ENABLED, value);
    }

    public static String reasoningEffort(){
        String value = getString(KEY_REASONING_EFFORT, "auto").trim().toLowerCase();
        return "low".equals(value) || "medium".equals(value) || "high".equals(value) ? value : "auto";
    }

    public static void setReasoningEffort(String value){
        if(Core.settings != null){
            String normalized = value == null ? "auto" : value.trim().toLowerCase();
            if(!"low".equals(normalized) && !"medium".equals(normalized) && !"high".equals(normalized)) normalized = "auto";
            Core.settings.put(KEY_REASONING_EFFORT, normalized);
        }
    }

    public static AgentLimits limits(){
        if(Core.settings == null) return AgentLimits.defaults();
        return new AgentLimits(Core.settings.getInt(KEY_MAX_TOOLS, AgentLimits.DEFAULT_TOOL_ROUNDS), Core.settings.getInt(KEY_MAX_REPAIRS, AgentLimits.DEFAULT_REPAIR_ATTEMPTS), 60000L);
    }

    private static String getString(String key, String fallback){
        return Core.settings == null ? fallback : Core.settings.getString(key, fallback);
    }

    private static int clamp(int value, int min, int max){
        return Math.max(min, Math.min(max, value));
    }
}
