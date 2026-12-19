package mlogcopilot.ui;

import arc.Core;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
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

    public static final String KEY_HUD = "mlogcopilot.show-hud";
    public static final String KEY_STREAMING = "mlogcopilot.streaming";
    public static final String KEY_TIMEOUT = "mlogcopilot.timeout-seconds";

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
        if("custom".equals(platform()) && (Core.settings == null || !Core.settings.has(KEY_PROVIDER))){
            return inferProtocol(endpoint(), "compatible");
        }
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
        sessionApiKey = apiKey == null ? "" : apiKey.trim();
        if(Core.settings == null) return;
        ProviderProfiles.Profile profile = ProviderProfiles.find(platform);
        if(profile == null) profile = ProviderProfiles.find("custom");
        Core.settings.put(KEY_PLATFORM, profile.id);
        Core.settings.put(KEY_PROVIDER, profile.provider);
        Core.settings.put(KEY_ENDPOINT, endpoint == null ? "" : endpoint);
        Core.settings.put(KEY_MODEL, model == null ? "" : model);
        setRememberKey(remember, sessionApiKey);
        saveLimits(maxTools, maxRepairs);
    }

    public static void selectPlatform(String id){
        ProviderProfiles.Profile profile = ProviderProfiles.find(id);
        if(profile == null || Core.settings == null) return;

        if(profile.hasDefaults() && !sameOrigin(endpoint(), profile.endpoint)){
            setRememberKey(false, "");
        }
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
        if(Core.settings == null) return;
        if(!sameOrigin(endpoint(), endpoint)) setRememberKey(false, "");
        Core.settings.put(KEY_ENDPOINT, endpoint == null ? "" : endpoint.trim());
    }

    public static void setModel(String model){
        if(Core.settings != null) Core.settings.put(KEY_MODEL, model == null ? "" : model.trim());
    }

    public static void setApiKey(String apiKey){
        sessionApiKey = apiKey == null ? "" : apiKey.trim();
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
        String value = getString(KEY_REASONING_EFFORT, "auto").trim().toLowerCase(Locale.ROOT);
        return "low".equals(value) || "medium".equals(value) || "high".equals(value) ? value : "auto";
    }

    public static void setReasoningEffort(String value){
        if(Core.settings != null){
            String normalized = value == null ? "auto" : value.trim().toLowerCase(Locale.ROOT);
            if(!"low".equals(normalized) && !"medium".equals(normalized) && !"high".equals(normalized)) normalized = "auto";
            Core.settings.put(KEY_REASONING_EFFORT, normalized);
        }
    }

    public static AgentLimits limits(){
        return new AgentLimits(
            getInt(KEY_MAX_TOOLS, AgentLimits.DEFAULT_TOOL_ROUNDS),
            getInt(KEY_MAX_REPAIRS, AgentLimits.DEFAULT_REPAIR_ATTEMPTS),
            timeoutSeconds() * 1000L
        );
    }

    public static boolean showHud(){
        return Core.settings == null || Core.settings.getBool(KEY_HUD, true);
    }

    public static boolean streaming(){
        return Core.settings == null || Core.settings.getBool(KEY_STREAMING, true);
    }

    public static int timeoutSeconds(){
        return clamp(getInt(KEY_TIMEOUT, 120), 10, 600);
    }

    static void saveOptions(boolean hud, boolean streaming, int timeout, String protocol){
        if(Core.settings == null) return;
        Core.settings.put(KEY_HUD, hud);
        Core.settings.put(KEY_STREAMING, streaming);
        Core.settings.put(KEY_TIMEOUT, clamp(timeout, 10, 600));
        Core.settings.put(KEY_PROVIDER, "responses".equals(protocol) ? "responses" : "compatible");
    }

    public static String configurationError(){
        return configurationError(endpoint(), model(), provider(), apiKey());
    }

    static String configurationError(String endpoint, String model, String protocol, String key){
        URI uri = parseEndpoint(endpoint);
        if(uri == null) return message("invalid-url", "Enter an HTTP or HTTPS endpoint without user info or fragments.");
        if(model == null || model.trim().isEmpty()) return message("invalid-model", "Enter a model ID.");
        if(key != null && (key.contains("\n") || key.contains("\r"))) return message("invalid-key", "Remove line breaks from the API key.");
        boolean responses = "responses".equals(protocol);
        if((responses && pathEndsWith(uri, "/chat/completions")) || (!responses && pathEndsWith(uri, "/responses"))){
            return message("invalid-protocol", "The protocol and endpoint do not match.");
        }
        return "";
    }

    static String inferProtocol(String endpoint, String fallback){
        URI uri = parseEndpoint(endpoint);
        if(uri == null) return fallback;
        if(pathEndsWith(uri, "/responses")) return "responses";
        if(pathEndsWith(uri, "/chat/completions")) return "compatible";
        return fallback;
    }

    static String switchProtocol(String endpoint, String protocol){
        if(inferProtocol(endpoint, protocol).equals(protocol)) return endpoint;
        String suffix = "responses".equals(protocol) ? "/responses" : "/chat/completions";
        int query = endpoint.indexOf('?');
        int end = query < 0 ? endpoint.length() : query;
        return endpoint.substring(0, end).replaceFirst("(?i)/(responses|chat/completions)/?$", suffix)
            + endpoint.substring(end);
    }

    private static boolean pathEndsWith(URI uri, String suffix){
        String path = uri.getPath().toLowerCase(Locale.ROOT);
        return path.endsWith(suffix) || path.endsWith(suffix + "/");
    }

    // A stored bearer token must not silently follow a profile change to another server.
    static boolean sameOrigin(String before, String after){
        URI a = parseEndpoint(before), b = parseEndpoint(after);
        return a != null && b != null && a.getScheme().equalsIgnoreCase(b.getScheme()) &&
            a.getHost().equalsIgnoreCase(b.getHost()) && port(a) == port(b);
    }

    private static URI parseEndpoint(String value){
        if(value == null) return null;
        try{
            URI uri = new URI(value.trim());
            boolean web = "http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme());
            return web && uri.getHost() != null && uri.getUserInfo() == null && uri.getFragment() == null &&
                uri.getPort() != 0 && uri.getPort() <= 65535 ? uri : null;
        }catch(URISyntaxException badUrl){
            return null;
        }
    }

    private static int port(URI uri){
        return uri.getPort() >= 0 ? uri.getPort() : ("https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80);
    }

    private static String message(String key, String fallback){
        return Core.bundle == null ? fallback : Core.bundle.get("mlogcopilot.setup." + key, fallback);
    }

    private static int getInt(String key, int fallback){
        return Core.settings == null ? fallback : Core.settings.getInt(key, fallback);
    }

    private static String getString(String key, String fallback){
        return Core.settings == null ? fallback : Core.settings.getString(key, fallback);
    }

    private static int clamp(int value, int min, int max){
        return Math.max(min, Math.min(max, value));
    }
}
