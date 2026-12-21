package mlogcopilot.llm;

import arc.util.serialization.JsonValue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.Charset;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Probes OpenAI-compatible {@code /models} endpoints (and falls back to known model limits)
 * to auto-detect max output tokens and context window. Android API 14 compatible.
 */
public final class ModelLimits{
    public static final int AUTO = 0;
    public static final int MAX_MANUAL_OUTPUT_TOKENS = 1_048_576;
    public static final int MIN_CONTEXT_WINDOW = 16_384;
    private static final Pattern OPENAI_O_SERIES = Pattern.compile("(^|[/_:-])(o1|o3|o4)([/_:-]|$)");
    public static final int DEFAULT_CONTEXT_WINDOW = 128_000;
    private static final int MAX_MODELS_BYTES = 512 * 1024;
    private static final Charset UTF_8 = Charset.forName("UTF-8");

    public static final class ProbeResult{
        public final int maxOutputTokens;
        public final int contextLength;
        public final String source;

        public ProbeResult(int maxOutputTokens, int contextLength, String source){
            this.maxOutputTokens = Math.max(0, maxOutputTokens);
            this.contextLength = Math.max(0, contextLength);
            this.source = source == null ? "none" : source;
        }

        public boolean hasLimit(){
            return maxOutputTokens > 0;
        }
    }

    private ModelLimits(){
    }

    public static ProbeResult detect(String endpoint, String apiKey, String model, int timeoutMillis){
        ProbeResult fromApi = probeModelsEndpoint(endpoint, apiKey, model, timeoutMillis);
        int apiMaxOut = fromApi == null ? 0 : fromApi.maxOutputTokens;
        int apiCtx = fromApi == null ? 0 : fromApi.contextLength;
        int maxOut = apiMaxOut > 0 ? apiMaxOut : inferKnownMaxOutput(model);
        int ctx = apiCtx > 0 ? apiCtx : inferKnownContextWindow(model);
        String source = (apiMaxOut > 0 || apiCtx > 0) ? "api" : ((maxOut > 0 || ctx > 0) ? "known" : "none");
        return new ProbeResult(maxOut, ctx, source);
    }

    public static ProbeResult probeModelsEndpoint(String endpoint, String apiKey, String model, int timeoutMillis){
        String modelsUrl = deriveModelsUrl(endpoint);
        if(modelsUrl == null || model == null || model.trim().isEmpty()) return null;
        HttpURLConnection conn = null;
        try{
            URL url = new URL(modelsUrl);
            conn = (HttpURLConnection)url.openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setRequestMethod("GET");
            int safeTimeout = Math.max(1500, Math.min(timeoutMillis <= 0 ? 5000 : timeoutMillis, 8000));
            conn.setConnectTimeout(safeTimeout);
            conn.setReadTimeout(safeTimeout);
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("User-Agent", "MlogCopilot/0.3.1");
            for(java.util.Map.Entry<String, String> h : SseHttpClient.resolveOpenCodeHeaders(modelsUrl, null).entrySet()){
                conn.setRequestProperty(h.getKey(), h.getValue());
            }
            if(apiKey != null && !apiKey.trim().isEmpty()){
                conn.setRequestProperty("Authorization", "Bearer " + apiKey.trim());
            }
            int code = conn.getResponseCode();
            if(code < 200 || code >= 300) return null;
            String body = readCapped(conn.getInputStream(), MAX_MODELS_BYTES);
            return parseModelsPayload(body, model.trim());
        }catch(Throwable ignored){
            return null;
        }finally{
            if(conn != null) conn.disconnect();
        }
    }

    public static String deriveModelsUrl(String endpoint){
        if(endpoint == null || endpoint.trim().isEmpty()) return null;
        try{
            URI uri = new URI(endpoint.trim());
            String scheme = uri.getScheme();
            if(scheme == null || (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme))) return null;
            String path = uri.getPath();
            if(path == null || path.isEmpty()) return null;
            String replaced = path.replaceFirst("(?i)/(chat/completions|responses|completions)/?$", "/models");
            if(replaced.equals(path)){
                if(path.endsWith("/models") || path.endsWith("/models/")) replaced = path;
                else return null;
            }
            URI out = new URI(uri.getScheme(), uri.getAuthority(), replaced, null, null);
            return out.toString();
        }catch(Throwable ignored){
            return null;
        }
    }

    static ProbeResult parseModelsPayload(String jsonText, String targetModel){
        if(jsonText == null || jsonText.trim().isEmpty() || targetModel == null || targetModel.isEmpty()) return null;
        try{
            JsonValue root = JsonSupport.parse(jsonText);
            if(root == null) return null;
            JsonValue list = root.get("data");
            if(list == null || !list.isArray()) list = root.get("models");
            if(list != null && list.isArray()){
                JsonValue matched = findModel(list, targetModel);
                if(matched != null) return extractLimits(matched);
            }else if(root.isObject() && matchesModelId(JsonSupport.string(root, "id", JsonSupport.string(root, "name", "")), targetModel)){
                return extractLimits(root);
            }
        }catch(RuntimeException ignored){
        }
        return null;
    }

    private static JsonValue findModel(JsonValue list, String target){
        JsonValue suffixMatch = null;
        for(JsonValue item : list){
            if(item == null || !item.isObject()) continue;
            String id = JsonSupport.string(item, "id", JsonSupport.string(item, "name", ""));
            if(id.equalsIgnoreCase(target)) return item;
            if(suffixMatch == null && matchesModelId(id, target)) suffixMatch = item;
        }
        return suffixMatch;
    }

    private static boolean matchesModelId(String candidate, String target){
        if(candidate == null || candidate.isEmpty()) return false;
        if(candidate.equalsIgnoreCase(target)) return true;
        String lowerC = candidate.toLowerCase(Locale.ROOT);
        String lowerT = target.toLowerCase(Locale.ROOT);
        return lowerC.endsWith("/" + lowerT) || lowerT.endsWith("/" + lowerC);
    }

    private static ProbeResult extractLimits(JsonValue obj){
        int maxOut = firstPositiveInt(obj,
            "max_output_tokens", "max_completion_tokens", "output_token_limit", "max_tokens");
        JsonValue topProvider = obj.get("top_provider");
        if(maxOut <= 0 && topProvider != null && topProvider.isObject()){
            maxOut = firstPositiveInt(topProvider, "max_completion_tokens", "max_output_tokens", "max_tokens");
        }
        int ctx = firstPositiveInt(obj, "context_length", "context_window", "input_token_limit", "max_model_len");
        if(ctx <= 0 && topProvider != null && topProvider.isObject()){
            ctx = firstPositiveInt(topProvider, "context_length", "context_window");
        }
        // Some OpenAI-compatible relays report context_length in max_tokens; ignore bogus values >= context_length.
        if(ctx >= 128_000 && maxOut >= ctx) maxOut = 0;
        if(maxOut > MAX_MANUAL_OUTPUT_TOKENS) maxOut = MAX_MANUAL_OUTPUT_TOKENS;
        return new ProbeResult(maxOut, ctx, (maxOut > 0 || ctx > 0) ? "api" : "none");
    }

    private static int firstPositiveInt(JsonValue obj, String... keys){
        for(String key : keys){
            JsonValue child = obj.get(key);
            if(child != null && child.isNumber()){
                int v = child.asInt();
                if(v > 0) return v;
            }
        }
        return 0;
    }

    /**
     * Fallback table for 2025-2026 models when the endpoint does not expose /models token limits.
     * Note: live /models API probing always takes precedence over this table.
     */
    public static int inferKnownMaxOutput(String model){
        if(model == null) return 0;
        String m = model.trim().toLowerCase(Locale.ROOT);
        if(m.isEmpty()) return 0;
        // OpenAI
        if(m.contains("gpt-5")) return 128_000;
        if(OPENAI_O_SERIES.matcher(m).find()) return 100_000;
        if(m.contains("gpt-4.1")) return 32_768;
        if(m.contains("gpt-4o")) return 16_384;
        // Anthropic Claude (4.6 / 4.8 / 5.x -> 128K; 3.7 / 4.0 / 4.5 -> 64K)
        boolean isClaude = m.contains("claude") || m.contains("opus") || m.contains("sonnet");
        if(m.contains("claude-5") || m.contains("opus-5") || m.contains("sonnet-5")
            || (isClaude && (m.contains("4-6") || m.contains("4.6") || m.contains("4-8") || m.contains("4.8")))) return 128_000;
        if(m.contains("claude-4") || m.contains("claude-sonnet-4") || m.contains("claude-opus-4")
            || m.contains("claude-haiku-4") || m.contains("claude-3-7") || m.contains("claude-3.7")) return 64_000;
        if(m.contains("claude-3-5") || m.contains("claude-3.5")) return 8_192;
        // Google Gemini
        if(m.contains("gemini-4") || m.contains("gemini-3") || m.contains("gemini-2.5")) return 65_536;
        if(m.contains("gemini-2.0") || m.contains("gemini-1.5")) return 8_192;
        // DeepSeek
        if(m.contains("deepseek-v4") || m.contains("deepseek-r2")
            || m.contains("deepseek-reasoner") || m.contains("deepseek-r1")) return 65_536;
        if(m.contains("deepseek-v3") || m.contains("deepseek-chat")) return 8_192;
        // Kimi / Qwen / GLM / MiniMax / Grok / Hunyuan / Llama / Mistral
        if(m.contains("kimi-k3") || m.contains("glm-5") || m.contains("minimax-m3")
            || m.contains("qwen3.8") || m.contains("qwen3.5") || m.contains("qwen-3.5")
            || m.contains("grok-4") || m.contains("hy4") || m.contains("hunyuan-4")) return 65_536;
        if(m.contains("kimi-k2") || m.contains("glm-4.5") || m.contains("glm-4.6") || m.contains("glm-4.7")
            || m.contains("minimax-m2") || m.contains("qwen3") || m.contains("qwq")
            || m.contains("grok-3") || m.contains("llama-4") || m.contains("mistral-large-3")) return 32_768;
        return 0;
    }

    /**
     * Fallback table for 2025-2026 model context windows when /models does not report context_length.
     * Live /models probing always takes precedence; provider overflow recovery still protects against any mismatch.
     */
    public static int inferKnownContextWindow(String model){
        if(model == null) return 0;
        String m = model.trim().toLowerCase(Locale.ROOT);
        if(m.isEmpty()) return 0;
        // 1M-class native context models (2025-2026)
        if(m.contains("gemini-4") || m.contains("gemini-3") || m.contains("gemini-2.5")
            || m.contains("gemini-2.0") || m.contains("gemini-1.5")) return 1_000_000;
        if(m.contains("gpt-5.4") || m.contains("gpt-5.5") || m.contains("gpt-5.6")
            || m.contains("gpt-4.1")) return 1_000_000;
        if(m.contains("claude-5") || m.contains("opus-5") || m.contains("sonnet-5")
            || m.contains("opus-4-6") || m.contains("opus-4.6")
            || m.contains("sonnet-4-6") || m.contains("sonnet-4.6")
            || m.contains("opus-4-8") || m.contains("opus-4.8")
            || m.contains("sonnet-4-8") || m.contains("sonnet-4.8")) return 1_000_000;
        if(m.contains("deepseek-v4") || m.contains("kimi-k3")
            || m.contains("qwen3.8") || m.contains("qwen3.5") || m.contains("qwen-3.5")
            || m.contains("minimax-m3") || m.contains("grok-4") || m.contains("llama-4")) return 1_000_000;
        // 400K-class models
        if(m.contains("gpt-5")) return 400_000;
        // 256K-class models
        if(m.contains("kimi-k2") || m.contains("qwen3") || m.contains("mistral-large-3")
            || m.contains("mistral-medium-3") || m.contains("hy4") || m.contains("hunyuan-4")) return 262_144;
        // 200K-class models
        if(m.contains("claude-4") || m.contains("claude-sonnet-4") || m.contains("claude-opus-4")
            || m.contains("claude-haiku-4") || m.contains("claude-3-7") || m.contains("claude-3.7")
            || m.contains("claude-3-5") || m.contains("claude-3.5")
            || OPENAI_O_SERIES.matcher(m).find()
            || m.contains("glm-5") || m.contains("glm-4.6") || m.contains("glm-4.7")
            || m.contains("minimax-m2")) return 200_000;
        // 128K-class models
        if(m.contains("deepseek-reasoner") || m.contains("deepseek-r2") || m.contains("deepseek-r1")
            || m.contains("deepseek-v3") || m.contains("deepseek-chat")
            || m.contains("gpt-4o") || m.contains("qwq") || m.contains("glm-4.5") || m.contains("grok-3")) return 128_000;
        return 0;
    }

    /** Resolves effective context window: probed/configured value > known model table > 128K default. */
    public static int resolveContextWindow(int configuredOrProbed, String model){
        if(configuredOrProbed >= MIN_CONTEXT_WINDOW) return configuredOrProbed;
        int known = inferKnownContextWindow(model);
        if(known >= MIN_CONTEXT_WINDOW) return known;
        return DEFAULT_CONTEXT_WINDOW;
    }

    private static String readCapped(InputStream in, int maxBytes) throws IOException{
        if(in == null) return "";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int total = 0;
        int read;
        try{
            while((read = in.read(buf)) >= 0){
                int take = Math.min(read, maxBytes - total);
                if(take > 0){
                    out.write(buf, 0, take);
                    total += take;
                }
                if(total >= maxBytes) break;
            }
        }finally{
            try{ in.close(); }catch(IOException ignored){}
        }
        return new String(out.toByteArray(), UTF_8);
    }
}
