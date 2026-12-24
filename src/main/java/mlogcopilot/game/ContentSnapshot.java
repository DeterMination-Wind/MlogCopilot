package mlogcopilot.game;

import java.util.Locale;

/** One captured game content item with both its internal Mlog name and localized display name. */
public final class ContentSnapshot{
    public final String name;
    public final String localizedName;
    public final String kind;

    public ContentSnapshot(String name, String localizedName, String kind){
        this.name = name == null ? "" : name;
        this.localizedName = localizedName == null ? "" : localizedName;
        this.kind = kind == null ? "" : kind;
    }

    public boolean matches(String query){
        if(query == null || query.isEmpty()) return true;
        String needle = query.trim().toLowerCase(Locale.ROOT);
        if(needle.isEmpty()) return true;
        return name.toLowerCase(Locale.ROOT).contains(needle)
            || localizedName.toLowerCase(Locale.ROOT).contains(needle);
    }
}
