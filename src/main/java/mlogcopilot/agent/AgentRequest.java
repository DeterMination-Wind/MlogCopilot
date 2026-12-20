package mlogcopilot.agent;

import arc.func.Cons;
import mlogcopilot.game.GameSnapshot;
import mlogcopilot.game.GameToolRegistry;
import mlogcopilot.knowledge.KnowledgeRepository;
import mlogcopilot.llm.LlmProvider;
import mlogcopilot.mlog.SugarBridge;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

public final class AgentRequest{
    public final AgentTask task;
    public final Cons<PlayerQuestion> askPlayer;
    public final boolean streaming;
    public final String prompt;
    public final String currentCode;
    public final boolean privileged;
    public final GameSnapshot snapshot;
    public final LlmProvider provider;
    public final String endpoint;
    public final String apiKey;
    public final String model;
    public final int maxOutputTokens;
    public final int contextWindowTokens;
    public final Double temperature;
    public final boolean thinkingEnabled;
    public final String reasoningEffort;
    public final AgentLimits limits;
    public final GameToolRegistry tools;
    public final KnowledgeRepository knowledgeRepository;
    public final Set<String> enabledKnowledgePacks;
    public final boolean preferLogicSugar;
    public final AgentSession session;

    private AgentRequest(Builder builder){
        task = builder.task;
        askPlayer = builder.askPlayer;
        streaming = builder.streaming;
        prompt = builder.prompt;
        currentCode = builder.currentCode;
        privileged = builder.privileged;
        snapshot = builder.snapshot == null ? GameSnapshot.empty() : builder.snapshot;
        provider = builder.provider;
        endpoint = builder.endpoint;
        apiKey = builder.apiKey;
        model = builder.model;
        maxOutputTokens = builder.maxOutputTokens;
        contextWindowTokens = builder.contextWindowTokens;
        temperature = builder.temperature;
        thinkingEnabled = builder.thinkingEnabled;
        reasoningEffort = builder.reasoningEffort;
        limits = builder.limits == null ? AgentLimits.defaults() : builder.limits;
        tools = builder.tools == null ? new GameToolRegistry() : builder.tools;
        knowledgeRepository = builder.knowledgeRepository == null ? KnowledgeRepository.getDefault() : builder.knowledgeRepository;
        boolean sugarAvailable = builder.preferLogicSugar != null ? builder.preferLogicSugar.booleanValue() : SugarBridge.isAvailable();
        Set<String> packs = builder.enabledKnowledgePacks == null
            ? knowledgeRepository.defaultEnabledPackIds(sugarAvailable)
            : new LinkedHashSet<>(builder.enabledKnowledgePacks);
        enabledKnowledgePacks = Collections.unmodifiableSet(packs);
        preferLogicSugar = sugarAvailable && enabledKnowledgePacks.contains(KnowledgeRepository.PACK_LOGICSUGAR_BLOCKS);
        session = builder.session;
    }

    public static Builder builder(){ return new Builder(); }

    public static final class Builder{
        private Cons<PlayerQuestion> askPlayer;
        private boolean streaming = true;
        private AgentTask task = AgentTask.GENERATE;
        private String prompt = "";
        private String currentCode = "";
        private boolean privileged;
        private GameSnapshot snapshot;
        private LlmProvider provider;
        private String endpoint = "";
        private String apiKey = "";
        private String model = "";
        private int maxOutputTokens = 0;
        private int contextWindowTokens = 0;
        private Double temperature;
        private boolean thinkingEnabled = true;
        private String reasoningEffort = "auto";
        private AgentLimits limits;
        private GameToolRegistry tools;
        private KnowledgeRepository knowledgeRepository;
        private Set<String> enabledKnowledgePacks;
        private Boolean preferLogicSugar;
        private AgentSession session;

        public Builder askPlayer(Cons<PlayerQuestion> value){ askPlayer = value; return this; }
        public Builder streaming(boolean value){ streaming = value; return this; }
        public Builder task(AgentTask value){ task = value == null ? AgentTask.GENERATE : value; return this; }
        public Builder prompt(String value){ prompt = value == null ? "" : value; return this; }
        public Builder currentCode(String value){ currentCode = value == null ? "" : value; return this; }
        public Builder privileged(boolean value){ privileged = value; return this; }
        public Builder snapshot(GameSnapshot value){ snapshot = value; return this; }
        public Builder provider(LlmProvider value){ provider = value; return this; }
        public Builder endpoint(String value){ endpoint = value == null ? "" : value; return this; }
        public Builder apiKey(String value){ apiKey = value == null ? "" : value; return this; }
        public Builder model(String value){ model = value == null ? "" : value; return this; }
        public Builder maxOutputTokens(int value){ maxOutputTokens = Math.max(0, value); return this; }
        public Builder contextWindowTokens(int value){ contextWindowTokens = Math.max(0, value); return this; }
        public Builder temperature(Double value){ temperature = value; return this; }
        public Builder thinkingEnabled(boolean value){ thinkingEnabled = value; return this; }
        public Builder reasoningEffort(String value){ reasoningEffort = value == null || value.length() == 0 ? "auto" : value; return this; }
        public Builder limits(AgentLimits value){ limits = value; return this; }
        public Builder tools(GameToolRegistry value){ tools = value; return this; }
        public Builder knowledgeRepository(KnowledgeRepository value){ knowledgeRepository = value; return this; }
        public Builder enabledKnowledgePacks(Set<String> value){ enabledKnowledgePacks = value; return this; }
        public Builder preferLogicSugar(Boolean value){ preferLogicSugar = value; return this; }
        public Builder session(AgentSession value){ session = value; return this; }
        public AgentRequest build(){ return new AgentRequest(this); }
    }
}
