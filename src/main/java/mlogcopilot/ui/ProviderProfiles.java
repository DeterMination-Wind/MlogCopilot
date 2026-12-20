package mlogcopilot.ui;

import arc.Core;

public final class ProviderProfiles{
    public static final String DEFAULT_ID = "ollama";

    private static final Profile[] PROFILES = {
        new Profile("openai", "mlogcopilot.platform.openai", "responses", "https://api.openai.com/v1/responses", "gpt-4.1-mini"),
        new Profile("deepseek", "mlogcopilot.platform.deepseek", "compatible", "https://api.deepseek.com/chat/completions", "deepseek-chat"),
        new Profile("opencode-go", "mlogcopilot.platform.opencode-go", "compatible", "https://opencode.ai/zen/go/v1/chat/completions", "deepseek-v4.1-flash"),
        new Profile("openrouter", "mlogcopilot.platform.openrouter", "compatible", "https://openrouter.ai/api/v1/chat/completions", "openai/gpt-4o-mini"),
        new Profile("siliconflow", "mlogcopilot.platform.siliconflow", "compatible", "https://api.siliconflow.cn/v1/chat/completions", "Qwen/Qwen2.5-72B-Instruct"),
        new Profile("newapi", "mlogcopilot.platform.newapi", "compatible", "http://127.0.0.1:3000/v1/chat/completions", "gpt-4o-mini"),
        new Profile("ollama", "mlogcopilot.platform.ollama", "compatible", "http://127.0.0.1:11434/v1/chat/completions", "qwen2.5-coder"),
        new Profile("vllm", "mlogcopilot.platform.vllm", "compatible", "http://127.0.0.1:8000/v1/chat/completions", "Qwen/Qwen2.5-Coder-7B-Instruct"),
        new Profile("custom", "mlogcopilot.platform.custom", "compatible", "", "")
    };

    private ProviderProfiles(){
    }

    public static Profile[] all(){
        return PROFILES.clone();
    }

    public static Profile find(String id){
        if(id != null){
            for(Profile profile : PROFILES){
                if(profile.id.equalsIgnoreCase(id)) return profile;
            }
        }
        return null;
    }

    public static Profile byEndpoint(String endpoint){
        if(endpoint != null){
            String trimmed = endpoint.trim();
            for(Profile profile : PROFILES){
                if(profile.endpoint.length() > 0 && profile.endpoint.equalsIgnoreCase(trimmed)) return profile;
            }
            String lower = trimmed.toLowerCase(java.util.Locale.ROOT);
            if(lower.contains("opencode.ai/zen/go") || lower.contains("opencode.ai/inference/go")){
                return find("opencode-go");
            }
        }
        return null;
    }

    public static String displayName(String id){
        Profile profile = find(id);
        if(profile == null) profile = find("custom");
        if(Core.bundle != null) return Core.bundle.get(profile.labelKey, profile.id);
        return profile.id;
    }

    public static final class Profile{
        public final String id;
        public final String labelKey;
        public final String provider;
        public final String endpoint;
        public final String model;

        private Profile(String id, String labelKey, String provider, String endpoint, String model){
            this.id = id;
            this.labelKey = labelKey;
            this.provider = provider;
            this.endpoint = endpoint;
            this.model = model;
        }

        public boolean hasDefaults(){
            return endpoint.length() > 0 && model.length() > 0;
        }
    }
}
