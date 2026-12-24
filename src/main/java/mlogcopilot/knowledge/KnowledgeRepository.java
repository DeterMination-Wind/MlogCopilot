package mlogcopilot.knowledge;

import arc.Core;
import arc.files.Fi;
import arc.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Pluggable knowledge base repository combining:
 * 1) Built-in curated packs (core pitfalls, LogicSugar blocks, practical patterns)
 * 2) Bundled upstream Mindcode documentation (from git submodule external/mindcode)
 * 3) Player-supplied custom local files in the Mindustry data directory (Desktop & Android safe)
 */
public final class KnowledgeRepository{
    public static final String PACK_CORE_PITFALLS = "core-pitfalls";
    public static final String PACK_LOGICSUGAR_BLOCKS = "logicsugar-blocks";
    public static final String PACK_PRACTICAL_PATTERNS = "practical-patterns";
    public static final String PACK_MINDCODE_TIPS = "mindcode-tips";
    public static final String PACK_MINDCODE_V8 = "mindcode-v8";
    public static final String PACK_MINDCODE_FUNCTIONS = "mindcode-functions";
    public static final String PACK_MINDCODE_BEST = "mindcode-best-practices";
    public static final String PACK_CUSTOM_LOCAL = "custom-local";

    public static final int DEFAULT_PAGE_CHARS = 4000;
    public static final int MAX_LOCAL_FILE_BYTES = 64 * 1024;
    public static final int MAX_LOCAL_FILES = 32;
    private static final int MAX_SEARCH_RESULTS = 8;
    private static final Charset UTF_8 = Charset.forName("UTF-8");

    private static volatile KnowledgeRepository defaultInstance;

    private final File customDirOverride;
    private final Object lock = new Object();
    private final Object reloadLock = new Object();
    private List<KnowledgePack> packs;
    private Map<String, KnowledgePack> byId;

    public KnowledgeRepository(){
        this(null);
    }

    /** Constructor for tests to point custom-local loading at a temporary directory. */
    public KnowledgeRepository(File customDirOverride){
        this.customDirOverride = customDirOverride;
        reload();
    }

    public static KnowledgeRepository getDefault(){
        KnowledgeRepository existing = defaultInstance;
        if(existing != null) return existing;
        synchronized(KnowledgeRepository.class){
            if(defaultInstance == null) defaultInstance = new KnowledgeRepository();
            return defaultInstance;
        }
    }

    public void reload(){
        synchronized(reloadLock){
        List<KnowledgePack> loaded = new ArrayList<>();
        loaded.addAll(BuiltinKnowledgePacks.all());

        addMindcodePack(loaded,
            PACK_MINDCODE_TIPS,
            "mlogcopilot.kb.pack.mindcode-tips.title", "Mindcode Tips & Tricks",
            "mlogcopilot.kb.pack.mindcode-tips.desc", "Upstream Mindcode guide: units, flags, buildings, printing, and Mlog tricks.",
            true,
            "/knowledge/mindcode/MINDUSTRY-TIPS-N-TRICKS.markdown");

        addMindcodePack(loaded,
            PACK_MINDCODE_V8,
            "mlogcopilot.kb.pack.mindcode-v8.title", "Mindustry v8 New Instructions",
            "mlogcopilot.kb.pack.mindcode-v8.desc", "Upstream Mindcode v8 guide: format, select, read/write vars, draw print, world ops.",
            true,
            "/knowledge/mindcode/MINDUSTRY-8.markdown");

        addMindcodePack(loaded,
            PACK_MINDCODE_BEST,
            "mlogcopilot.kb.pack.mindcode-best-practices.title", "Mindcode Best Practices",
            "mlogcopilot.kb.pack.mindcode-best-practices.desc", "Upstream Mindcode optimization & structuring patterns.",
            false,
            "/knowledge/mindcode/BEST-PRACTICES.markdown");

        addMindcodePack(loaded,
            PACK_MINDCODE_FUNCTIONS,
            "mlogcopilot.kb.pack.mindcode-functions.title", "Mindustry 8.2 Full Functions",
            "mlogcopilot.kb.pack.mindcode-functions.desc", "Upstream Mindcode 8.2 full instruction & function reference (large, opt-in).",
            false,
            "/knowledge/mindcode/FUNCTIONS-82.markdown");

        loaded.add(loadCustomLocalPack());

        Map<String, KnowledgePack> index = new LinkedHashMap<>();
        for(KnowledgePack pack : loaded){
            index.put(pack.id, pack);
        }
        synchronized(lock){
            this.packs = Collections.unmodifiableList(loaded);
            this.byId = Collections.unmodifiableMap(index);
        }
        }
    }

    public List<KnowledgePack> packs(){
        synchronized(lock){
            return packs;
        }
    }

    public KnowledgePack pack(String id){
        if(id == null) return null;
        synchronized(lock){
            return byId.get(id);
        }
    }

    public Set<String> defaultEnabledPackIds(boolean sugarAvailable){
        Set<String> enabled = new LinkedHashSet<>();
        for(KnowledgePack pack : packs()){
            if(PACK_LOGICSUGAR_BLOCKS.equals(pack.id)){
                if(sugarAvailable) enabled.add(pack.id);
            }else if(PACK_CUSTOM_LOCAL.equals(pack.id)){
                if(!pack.entries.isEmpty()) enabled.add(pack.id);
            }else if(pack.defaultEnabled){
                enabled.add(pack.id);
            }
        }
        return enabled;
    }

    public int estimateTotalIndexTokens(Set<String> enabledPackIds, boolean privileged){
        int total = 32;
        for(KnowledgePack pack : packs()){
            if(!isEnabled(pack.id, enabledPackIds)) continue;
            if(pack.entries.isEmpty()) continue;
            total += pack.estimatedIndexTokens(privileged);
        }
        return total;
    }

    /**
     * Builds a compact System Prompt index listing enabled packs and entry handles so the AI can
     * discover relevant topics without bloating the prompt context.
     */
    public String buildPromptIndex(Set<String> enabledPackIds, boolean privileged, boolean sugarAvailable){
        StringBuilder out = new StringBuilder();
        int packCount = 0;
        for(KnowledgePack pack : packs()){
            if(!isEnabled(pack.id, enabledPackIds)) continue;
            if(pack.entries.isEmpty()) continue;
            packCount++;
            out.append("- ").append(pack.id).append(" (").append(pack.fallbackTitle).append("): ");
            int shown = 0;
            int hidden = 0;
            for(KnowledgeEntry entry : pack.entries){
                if(entry.privilegedOnly && !privileged) continue;
                if(shown < 12){
                    if(shown > 0) out.append(", ");
                    out.append(entry.entryId);
                    shown++;
                }else{
                    hidden++;
                }
            }
            if(hidden > 0){
                out.append(" (+").append(hidden).append(" more; use search_knowledge)");
            }
            out.append('\n');
        }
        if(packCount == 0) return "";
        StringBuilder header = new StringBuilder();
        header.append("Enabled knowledge packs (call search_knowledge or read_knowledge_entry to fetch details on demand):\n");
        if(sugarAvailable && isEnabled(PACK_LOGICSUGAR_BLOCKS, enabledPackIds)){
            header.append("LogicSugar is active: consult logicsugar-blocks/unit-control-blocks and structured-control-flow before writing code.\n");
        }
        header.append(out);
        return header.toString().trim();
    }

    public Map<String, Object> search(Set<String> enabledPackIds, boolean privileged, String query, String packFilter, int offset){
        String normalizedQuery = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        List<String> terms = tokenize(normalizedQuery);
        int safeOffset = Math.max(0, offset);

        List<ScoredEntry> matches = new ArrayList<>();
        for(KnowledgePack pack : packs()){
            if(!isEnabled(pack.id, enabledPackIds)) continue;
            if(packFilter != null && !packFilter.trim().isEmpty() && !pack.id.equalsIgnoreCase(packFilter.trim())) continue;
            for(KnowledgeEntry entry : pack.entries){
                if(entry.privilegedOnly && !privileged) continue;
                int score = scoreEntry(entry, normalizedQuery, terms);
                if(score > 0){
                    matches.add(new ScoredEntry(entry, score));
                }
            }
        }

        Collections.sort(matches, new Comparator<ScoredEntry>(){
            @Override
            public int compare(ScoredEntry a, ScoredEntry b){
                int cmp = b.score > a.score ? 1 : (b.score < a.score ? -1 : 0);
                if(cmp != 0) return cmp;
                cmp = a.entry.packId.compareTo(b.entry.packId);
                return cmp != 0 ? cmp : a.entry.entryId.compareTo(b.entry.entryId);
            }
        });

        List<Map<String, Object>> page = new ArrayList<>();
        int end = Math.min(matches.size(), safeOffset + MAX_SEARCH_RESULTS);
        for(int i = safeOffset; i < end; i++){
            KnowledgeEntry entry = matches.get(i).entry;
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("pack", entry.packId);
            item.put("entry", entry.entryId);
            item.put("title", entry.title);
            item.put("summary", entry.summary);
            item.put("snippet", buildSnippet(entry.content, terms));
            item.put("chars", entry.content.length());
            page.add(item);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("query", query == null ? "" : query.trim());
        result.put("total_matches", matches.size());
        result.put("offset", safeOffset);
        result.put("returned", page.size());
        if(end < matches.size()) result.put("next_offset", end);
        result.put("results", page);
        return result;
    }

    public Map<String, Object> readEntry(Set<String> enabledPackIds, boolean privileged, String packId, String entryId, int offset){
        if(packId == null || packId.trim().isEmpty() || entryId == null || entryId.trim().isEmpty()){
            return errorMap("Both 'pack' and 'entry' are required.");
        }
        String pId = packId.trim();
        String eId = entryId.trim();
        if(!isEnabled(pId, enabledPackIds)){
            return errorMap("Knowledge pack '" + pId + "' is not enabled.");
        }
        KnowledgePack pack = pack(pId);
        if(pack == null){
            return errorMap("Unknown knowledge pack '" + pId + "'.");
        }
        KnowledgeEntry entry = pack.findEntry(eId);
        if(entry == null){
            return errorMap("Unknown entry '" + eId + "' in pack '" + pId + "'.");
        }
        if(entry.privilegedOnly && !privileged){
            return errorMap("Entry '" + pId + "/" + eId + "' requires a privileged World Processor.");
        }
        String content = entry.content;
        int safeOffset = Math.max(0, Math.min(offset, content.length()));
        int end = Math.min(content.length(), safeOffset + DEFAULT_PAGE_CHARS);
        // Prefer breaking on a newline near the page boundary
        if(end < content.length()){
            int nl = content.lastIndexOf('\n', end);
            if(nl > safeOffset + DEFAULT_PAGE_CHARS / 2){
                end = nl + 1;
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("pack", entry.packId);
        result.put("entry", entry.entryId);
        result.put("title", entry.title);
        result.put("offset", safeOffset);
        result.put("total_chars", content.length());
        result.put("has_more", end < content.length());
        if(end < content.length()) result.put("next_offset", end);
        result.put("content", content.substring(safeOffset, end));
        return result;
    }

    private static boolean isEnabled(String packId, Set<String> enabledPackIds){
        return enabledPackIds != null && enabledPackIds.contains(packId);
    }

    private static Map<String, Object> errorMap(String message){
        Map<String, Object> err = new LinkedHashMap<>();
        err.put("error", message);
        return err;
    }

    private void addMindcodePack(List<KnowledgePack> target, String packId, String titleKey, String fallbackTitle,
                                 String descKey, String fallbackDesc, boolean defaultEnabled, String resourcePath){
        String raw = readClasspathResource(resourcePath);
        List<KnowledgeEntry> entries = raw == null || raw.trim().isEmpty()
            ? Collections.<KnowledgeEntry>emptyList()
            : splitMarkdownSections(packId, raw);
        target.add(new KnowledgePack(
            packId, titleKey, fallbackTitle, descKey, fallbackDesc,
            defaultEnabled, false, KnowledgePack.SourceType.MINDCODE_SUBMODULE, entries
        ));
    }

    private KnowledgePack loadCustomLocalPack(){
        List<KnowledgeEntry> entries = new ArrayList<>();
        File dir = resolveCustomDir();
        if(dir != null && dir.isDirectory()){
            File[] files = dir.listFiles();
            if(files != null){
                Arrays.sort(files, new Comparator<File>(){
                    @Override
                    public int compare(File a, File b){
                        return a.getName().compareToIgnoreCase(b.getName());
                    }
                });
                int loadedCount = 0;
                Set<String> usedIds = new HashSet<>();
                for(File file : files){
                    if(loadedCount >= MAX_LOCAL_FILES) break;
                    if(!file.isFile() || !isSupportedCustomFile(file.getName())) continue;
                    try{
                        String rootPath = dir.getCanonicalPath();
                        String filePath = file.getCanonicalPath();
                        String prefix = rootPath.endsWith(File.separator) ? rootPath : (rootPath + File.separator);
                        if(!filePath.startsWith(prefix)) continue;
                    }catch(IOException ignored){
                        continue;
                    }
                    String text = readFileCapped(file, MAX_LOCAL_FILE_BYTES);
                    if(text == null || text.trim().isEmpty()) continue;
                    String baseId = slugify(stripExtension(file.getName()));
                    if(baseId.isEmpty()) baseId = "custom-" + (loadedCount + 1);
                    String entryId = baseId;
                    int suffix = 2;
                    while(!usedIds.add(entryId)) entryId = baseId + "-" + suffix++;
                    String title = firstHeadingOrName(text, file.getName());
                    String summary = firstSummaryLine(text);
                    entries.add(new KnowledgeEntry(
                        PACK_CUSTOM_LOCAL, entryId, title, summary,
                        Arrays.asList("custom", file.getName().toLowerCase(Locale.ROOT)),
                        text, false
                    ));
                    loadedCount++;
                }
            }
        }
        return new KnowledgePack(
            PACK_CUSTOM_LOCAL,
            "mlogcopilot.kb.pack.custom-local.title",
            "Custom Local Knowledge",
            "mlogcopilot.kb.pack.custom-local.desc",
            "User-added .md/.markdown/.mlog/.txt/.py/.ts/.cpp files in mlogcopilot/knowledge.",
            !entries.isEmpty(),
            false,
            KnowledgePack.SourceType.LOCAL_DIR,
            entries
        );
    }

    public File resolveCustomDir(){
        if(customDirOverride != null) return customDirOverride;
        try{
            if(Core.settings != null){
                Fi dataDir = Core.settings.getDataDirectory();
                if(dataDir != null){
                    return dataDir.child("mlogcopilot/knowledge").file();
                }
            }
        }catch(Throwable ignored){
        }
        return null;
    }

    static List<KnowledgeEntry> splitMarkdownSections(String packId, String markdown){
        String normalized = markdown.replace("\r\n", "\n");
        String[] lines = normalized.split("\n", -1);
        List<KnowledgeEntry> entries = new ArrayList<>();
        Set<String> usedIds = new HashSet<>();

        String currentTitle = null;
        StringBuilder currentBody = new StringBuilder();
        boolean inCodeFence = false;

        for(String line : lines){
            String trimmed = line.trim();
            if(trimmed.startsWith("```")){
                inCodeFence = !inCodeFence;
            }
            if(!inCodeFence && (line.startsWith("## ") || line.startsWith("# "))){
                if(currentTitle != null && currentBody.length() > 0){
                    addSectionEntry(entries, usedIds, packId, currentTitle, currentBody.toString());
                }
                currentTitle = line.replaceFirst("^#+\\s+", "").trim();
                currentBody.setLength(0);
                currentBody.append(line).append('\n');
            }else{
                if(currentTitle == null){
                    currentTitle = "Overview";
                }
                currentBody.append(line).append('\n');
            }
        }
        if(currentTitle != null && currentBody.length() > 0){
            addSectionEntry(entries, usedIds, packId, currentTitle, currentBody.toString());
        }
        return entries;
    }

    private static void addSectionEntry(List<KnowledgeEntry> entries, Set<String> usedIds, String packId, String title, String body){
        String trimmed = body.trim();
        if(trimmed.length() < 24) return;
        String baseId = slugify(title);
        if(baseId.isEmpty()) baseId = "section-" + (entries.size() + 1);
        String entryId = baseId;
        int suffix = 2;
        while(!usedIds.add(entryId)){
            entryId = baseId + "-" + suffix++;
        }
        boolean privilegedOnly = isPrivilegedSection(title);
        String summary = firstSummaryLine(trimmed);
        entries.add(new KnowledgeEntry(packId, entryId, title, summary, tokenize(title), trimmed, privilegedOnly));
    }

    private static boolean isPrivilegedSection(String title){
        String lower = title == null ? "" : title.toLowerCase(Locale.ROOT);
        return lower.contains("world processor") || lower.contains("world instructions") || lower.contains("privileged");
    }

    private static int scoreEntry(KnowledgeEntry entry, String fullQuery, List<String> terms){
        if(terms.isEmpty()) return 1;
        String title = entry.title.toLowerCase(Locale.ROOT);
        String id = entry.entryId.toLowerCase(Locale.ROOT);
        String summary = entry.summary.toLowerCase(Locale.ROOT);
        String content = entry.content.toLowerCase(Locale.ROOT);

        int score = 0;
        if(!fullQuery.isEmpty()){
            if(id.equals(fullQuery)) score += 60;
            else if(id.contains(fullQuery)) score += 35;
            if(title.contains(fullQuery)) score += 30;
            if(content.contains(fullQuery)) score += 15;
        }
        for(String term : terms){
            if(id.contains(term)) score += 16;
            if(title.contains(term)) score += 12;
            if(summary.contains(term)) score += 6;
            for(String tag : entry.tags){
                if(tag.toLowerCase(Locale.ROOT).contains(term)){
                    score += 10;
                    break;
                }
            }
            if(content.contains(term)) score += 3;
        }
        return score;
    }

    private static String buildSnippet(String content, List<String> terms){
        if(content == null || content.isEmpty()) return "";
        String lower = content.toLowerCase(Locale.ROOT);
        int hit = -1;
        for(String term : terms){
            int idx = lower.indexOf(term);
            if(idx >= 0 && (hit < 0 || idx < hit)) hit = idx;
        }
        int start = hit < 0 ? 0 : Math.max(0, hit - 80);
        int end = Math.min(content.length(), start + 260);
        String snippet = content.substring(start, end).replace('\n', ' ').replaceAll("\\s+", " ").trim();
        if(start > 0) snippet = "..." + snippet;
        if(end < content.length()) snippet = snippet + "...";
        return snippet;
    }

    private static List<String> tokenize(String text){
        if(text == null || text.isEmpty()) return Collections.emptyList();
        String[] raw = text.toLowerCase(Locale.ROOT).split("[^a-z0-9_@\\u4e00-\\u9fff-]+");
        List<String> out = new ArrayList<>();
        for(String token : raw){
            if(token.length() >= 2) out.add(token);
        }
        return out;
    }

    private static String slugify(String raw){
        if(raw == null) return "";
        String lower = raw.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-");
        lower = lower.replaceAll("^-+|-+$", "");
        if(lower.length() > 48) lower = lower.substring(0, 48).replaceAll("-+$", "");
        return lower;
    }

    private static String stripExtension(String name){
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private static boolean isSupportedCustomFile(String name){
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".md") || lower.endsWith(".markdown") || lower.endsWith(".mlog")
            || lower.endsWith(".txt") || lower.endsWith(".py") || lower.endsWith(".ts") || lower.endsWith(".cpp");
    }

    private static String firstHeadingOrName(String text, String fallback){
        for(String line : text.split("\n")){
            String trimmed = line.trim();
            if(trimmed.startsWith("#")){
                String heading = trimmed.replaceFirst("^#+\\s*", "").trim();
                if(!heading.isEmpty()) return heading;
            }
        }
        return fallback;
    }

    private static String firstSummaryLine(String text){
        for(String line : text.split("\n")){
            String trimmed = line.trim();
            if(trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("```") || trimmed.startsWith("---")) continue;
            if(trimmed.length() > 140) return trimmed.substring(0, 140) + "...";
            return trimmed;
        }
        return "";
    }

    private static String readClasspathResource(String resourcePath){
        InputStream in = KnowledgeRepository.class.getResourceAsStream(resourcePath);
        if(in == null){
            try{ Log.warn("[MlogCopilot] Bundled knowledge resource not found: @", resourcePath); }catch(Throwable ignored){}
            return null;
        }
        try{
            return readStream(in, 512 * 1024);
        }catch(IOException ignored){
            return null;
        }finally{
            try{ in.close(); }catch(IOException ignored){}
        }
    }

    private static String readFileCapped(File file, int maxBytes){
        InputStream in = null;
        try{
            in = new FileInputStream(file);
            return readStream(in, maxBytes);
        }catch(IOException ignored){
            return null;
        }finally{
            if(in != null){
                try{ in.close(); }catch(IOException ignored){}
            }
        }
    }

    private static String readStream(InputStream in, int maxBytes) throws IOException{
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int total = 0;
        int read;
        while((read = in.read(buf)) >= 0){
            int toWrite = Math.min(read, maxBytes - total);
            if(toWrite > 0){
                out.write(buf, 0, toWrite);
                total += toWrite;
            }
            if(total >= maxBytes) break;
        }
        return new String(out.toByteArray(), UTF_8);
    }

    private static final class ScoredEntry{
        final KnowledgeEntry entry;
        final int score;

        ScoredEntry(KnowledgeEntry entry, int score){
            this.entry = entry;
            this.score = score;
        }
    }
}
