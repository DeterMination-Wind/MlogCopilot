package mlogcopilot.knowledge;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** One addressable knowledge document/section inside a {@link KnowledgePack}. */
public final class KnowledgeEntry{
    public final String packId;
    public final String entryId;
    public final String title;
    public final String summary;
    public final List<String> tags;
    public final String content;
    public final boolean privilegedOnly;

    public KnowledgeEntry(String packId, String entryId, String title, String summary, List<String> tags, String content, boolean privilegedOnly){
        this.packId = packId == null ? "" : packId;
        this.entryId = entryId == null ? "" : entryId;
        this.title = title == null ? "" : title;
        this.summary = summary == null ? "" : summary;
        this.tags = tags == null ? Collections.<String>emptyList() : Collections.unmodifiableList(new ArrayList<>(tags));
        this.content = content == null ? "" : content;
        this.privilegedOnly = privilegedOnly;
    }
}
