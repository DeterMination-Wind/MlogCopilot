package mlogcopilot.knowledge;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** A selectable knowledge pack that players can toggle in SettingsDialog. */
public final class KnowledgePack{
    public enum SourceType{
        BUILTIN,
        MINDCODE_SUBMODULE,
        LOCAL_DIR
    }

    public final String id;
    public final String titleKey;
    public final String fallbackTitle;
    public final String descKey;
    public final String fallbackDesc;
    public final boolean defaultEnabled;
    public final boolean sugarRecommended;
    public final SourceType sourceType;
    public final List<KnowledgeEntry> entries;

    public KnowledgePack(String id, String titleKey, String fallbackTitle, String descKey, String fallbackDesc,
                         boolean defaultEnabled, boolean sugarRecommended, SourceType sourceType, List<KnowledgeEntry> entries){
        this.id = id == null ? "" : id;
        this.titleKey = titleKey == null ? "" : titleKey;
        this.fallbackTitle = fallbackTitle == null ? id : fallbackTitle;
        this.descKey = descKey == null ? "" : descKey;
        this.fallbackDesc = fallbackDesc == null ? "" : fallbackDesc;
        this.defaultEnabled = defaultEnabled;
        this.sugarRecommended = sugarRecommended;
        this.sourceType = sourceType == null ? SourceType.BUILTIN : sourceType;
        this.entries = entries == null ? Collections.<KnowledgeEntry>emptyList() : Collections.unmodifiableList(new ArrayList<>(entries));
    }

    public KnowledgeEntry findEntry(String entryId){
        if(entryId == null) return null;
        for(KnowledgeEntry entry : entries){
            if(entry.entryId.equals(entryId)) return entry;
        }
        return null;
    }

    /** Rough prompt index token cost (~4 chars/token) when this pack is enabled. */
    public int estimatedIndexTokens(boolean privileged){
        int chars = id.length() + fallbackTitle.length() + 16;
        for(KnowledgeEntry entry : entries){
            if(entry.privilegedOnly && !privileged) continue;
            chars += entry.entryId.length() + entry.title.length() + 6;
        }
        return Math.max(1, (chars + 3) / 4);
    }
}
