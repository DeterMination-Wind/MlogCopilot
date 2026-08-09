package mlogcopilot.game;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class ModulePlan{
    public final String name;
    public final List<ModuleEntry> entries;
    public final List<String> dependencies;
    public final List<String> requiredLinks;
    public final List<String> warnings;
    public final int memoryRequirement;
    public final boolean partialWriteRisk;

    public ModulePlan(String name, List<ModuleEntry> entries, List<String> dependencies, List<String> requiredLinks, List<String> warnings, int memoryRequirement, boolean partialWriteRisk){
        this.name = name == null ? "" : name;
        this.entries = Collections.unmodifiableList(new ArrayList<ModuleEntry>(entries == null ? Collections.<ModuleEntry>emptyList() : entries));
        this.dependencies = Collections.unmodifiableList(new ArrayList<String>(dependencies == null ? Collections.<String>emptyList() : dependencies));
        this.requiredLinks = Collections.unmodifiableList(new ArrayList<String>(requiredLinks == null ? Collections.<String>emptyList() : requiredLinks));
        this.warnings = Collections.unmodifiableList(new ArrayList<String>(warnings == null ? Collections.<String>emptyList() : warnings));
        this.memoryRequirement = Math.max(0, memoryRequirement);
        this.partialWriteRisk = partialWriteRisk;
    }

    public static final class ModuleEntry{
        public final int processorId;
        public final int x;
        public final int y;
        public final String code;
        public final String codeHash;
        public final List<String> inputs;
        public final List<String> outputs;
        public final List<String> links;

        public ModuleEntry(int processorId, int x, int y, String code, String codeHash, List<String> inputs, List<String> outputs, List<String> links){
            this.processorId = processorId;
            this.x = x;
            this.y = y;
            this.code = code == null ? "" : code;
            this.codeHash = codeHash == null ? "" : codeHash;
            this.inputs = Collections.unmodifiableList(new ArrayList<String>(inputs == null ? Collections.<String>emptyList() : inputs));
            this.outputs = Collections.unmodifiableList(new ArrayList<String>(outputs == null ? Collections.<String>emptyList() : outputs));
            this.links = Collections.unmodifiableList(new ArrayList<String>(links == null ? Collections.<String>emptyList() : links));
        }
    }
}
