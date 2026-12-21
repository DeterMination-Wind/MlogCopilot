package mlogcopilot.ui;

import arc.Core;
import arc.files.Fi;
import mlogcopilot.util.Hashing;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

/**
 * Android API 14-safe atomic storage for user-saved MLOG/LogicSugar drafts and automatic crash recovery snapshots.
 * Uses Mindustry's app data directory (no external storage permissions required on Android).
 * All recovery writes and clears are serialized through a single O(1)-RAM coalescing queue with monotonic
 * generation tokens so stale async writes can never resurrect a cleared snapshot.
 */
public final class DraftStore{
    private static final Charset UTF_8 = Charset.forName("UTF-8");
    private static final int MAX_FILE_BYTES = 256 * 1024;
    private static final int MAX_LISTED_DRAFTS = 60;
    private static final String RECOVERY_CODE_FILE = "latest.mlog";
    private static final String RECOVERY_META_FILE = "latest.meta";
    private static final Pattern RESERVED_WIN_NAME = Pattern.compile("^(?i)(CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])(\\..*)?$");
    private static final Pattern SECRET_PATTERN = Pattern.compile("(?:Bearer\\s+[A-Za-z0-9._~+/=-]{12,}|sk-[A-Za-z0-9_-]{16,})");

    private static final Object RECOVERY_IO_LOCK = new Object();
    private static final Object FLUSH_MONITOR = new Object();
    private static final AtomicLong RECOVERY_GEN = new AtomicLong(0L);
    private static final AtomicReference<RecoveryOp> PENDING_OP = new AtomicReference<RecoveryOp>(null);
    private static final AtomicBoolean DRAIN_SCHEDULED = new AtomicBoolean(false);
    private static volatile boolean drainInFlight;
    private static volatile String lastCachedCode = "";
    private static volatile RecoverySnapshot cachedRecovery;
    private static volatile boolean recoveryCacheLoaded;

    private static final ExecutorService WRITER = Executors.newSingleThreadExecutor(new ThreadFactory(){
        @Override public Thread newThread(Runnable r){
            Thread t = new Thread(r, "MlogCopilot-DraftCache");
            t.setDaemon(true);
            return t;
        }
    });

    private static final class RecoveryOp{
        final boolean clear;
        final long gen;
        final File dir;
        final String target;
        final String prompt;
        final String code;

        RecoveryOp(boolean clear, long gen, File dir, String target, String prompt, String code){
            this.clear = clear;
            this.gen = gen;
            this.dir = dir;
            this.target = target;
            this.prompt = prompt;
            this.code = code;
        }
    }

    private DraftStore(){
    }

    public static final class SavedDraft{
        public final String fileName;
        public final long lastModified;
        public final int lineCount;
        public final String code;

        public SavedDraft(String fileName, long lastModified, int lineCount, String code){
            this.fileName = fileName;
            this.lastModified = lastModified;
            this.lineCount = lineCount;
            this.code = code == null ? "" : code;
        }
    }

    public static final class RecoverySnapshot{
        public final String target;
        public final String prompt;
        public final String code;
        public final long savedAtMillis;
        public final int lineCount;

        public RecoverySnapshot(String target, String prompt, String code, long savedAtMillis){
            this.target = target == null ? "" : target;
            this.prompt = prompt == null ? "" : prompt;
            this.code = code == null ? "" : code;
            this.savedAtMillis = savedAtMillis;
            this.lineCount = countLines(this.code);
        }
    }

    static File resolveRootDir(){
        try{
            if(Core.settings != null){
                Fi dataDir = Core.settings.getDataDirectory();
                if(dataDir != null){
                    File dir = dataDir.child("mlogcopilot").file();
                    if(dir != null) return dir;
                }
            }
        }catch(Throwable ignored){
        }
        return null;
    }

    public static File savedDir(){
        return resolveSubDir("saved");
    }

    public static File recoveryDir(){
        return resolveSubDir("recovery");
    }

    private static File resolveSubDir(String sub){
        File root = resolveRootDir();
        if(root == null) return null;
        File dir = new File(root, sub);
        if(!dir.exists() && !dir.mkdirs() && !dir.isDirectory()) return null;
        return dir;
    }

    private static boolean isContainedInDir(File dir, File target){
        if(dir == null || target == null) return false;
        try{
            String rootPath = dir.getCanonicalPath();
            String targetPath = target.getCanonicalPath();
            String prefix = rootPath.endsWith(File.separator) ? rootPath : (rootPath + File.separator);
            return targetPath.startsWith(prefix);
        }catch(IOException ignored){
            return false;
        }
    }

    public static String defaultDraftName(String target){
        String stamp = new SimpleDateFormat("MMdd-HHmmss", Locale.ROOT).format(new Date());
        String base = sanitizeBaseName(target);
        if(base.isEmpty()) base = "draft";
        if(base.length() > 24) base = base.substring(0, 24);
        return base + "-" + stamp + ".mlog";
    }

    public static String saveDraft(String rawName, String code){
        return saveDraftToDir(savedDir(), rawName, code);
    }

    static String saveDraftToDir(File dir, String rawName, String code){
        if(dir == null) return "ERR:Storage directory unavailable";
        if(code == null || code.trim().isEmpty()) return "ERR:Draft is empty";
        String fileName = normalizeFileName(rawName);
        File target = new File(dir, fileName);
        if(!isContainedInDir(dir, target)) return "ERR:Invalid draft filename";
        try{
            writeAtomic(target, code.replace("\r\n", "\n").replace('\r', '\n'));
            return fileName;
        }catch(IOException error){
            return "ERR:" + (error.getMessage() == null ? "Failed to save draft" : error.getMessage());
        }
    }

    public static List<SavedDraft> listSaved(){
        return listSavedInDir(savedDir(), true);
    }

    /** Metadata-only listing for UI dialogs; avoids loading up to 15 MB of draft text into UI heap. */
    public static List<SavedDraft> listSavedMeta(){
        return listSavedInDir(savedDir(), false);
    }

    static List<SavedDraft> listSavedInDir(File dir){
        return listSavedInDir(dir, true);
    }

    static List<SavedDraft> listSavedInDir(File dir, boolean includeCode){
        List<SavedDraft> result = new ArrayList<SavedDraft>();
        if(dir == null || !dir.isDirectory()) return result;
        File[] files = dir.listFiles();
        if(files == null || files.length == 0) return result;
        Arrays.sort(files, new Comparator<File>(){
            @Override public int compare(File a, File b){
                long diff = b.lastModified() - a.lastModified();
                return diff == 0L ? a.getName().compareTo(b.getName()) : (diff > 0L ? 1 : -1);
            }
        });
        for(File file : files){
            if(result.size() >= MAX_LISTED_DRAFTS) break;
            if(file == null || !file.isFile()) continue;
            String name = file.getName();
            if(name.endsWith(".tmp") || name.endsWith(".bak")) continue;
            if(!isContainedInDir(dir, file)) continue;
            if(includeCode){
                String content = readFileSafe(file);
                if(content == null) continue;
                result.add(new SavedDraft(name, file.lastModified(), countLines(content), content));
            }else{
                int lines = countFileLinesSafe(file);
                if(lines < 0) continue;
                result.add(new SavedDraft(name, file.lastModified(), lines, ""));
            }
        }
        return result;
    }

    public static String readSavedCode(String fileName){
        return readSavedCodeInDir(savedDir(), fileName);
    }

    static String readSavedCodeInDir(File dir, String fileName){
        if(dir == null || fileName == null || fileName.isEmpty()) return null;
        if(fileName.indexOf('/') >= 0 || fileName.indexOf('\\') >= 0 || fileName.contains("..")) return null;
        File target = new File(dir, fileName);
        if(!target.isFile() || !isContainedInDir(dir, target)) return null;
        return readFileSafe(target);
    }

    public static boolean deleteSaved(String fileName){
        return deleteSavedInDir(savedDir(), fileName);
    }

    static boolean deleteSavedInDir(File dir, String fileName){
        if(dir == null || fileName == null || fileName.isEmpty()) return false;
        if(fileName.indexOf('/') >= 0 || fileName.indexOf('\\') >= 0 || fileName.contains("..")) return false;
        File target = new File(dir, fileName);
        if(!target.isFile() || !isContainedInDir(dir, target)) return false;
        return target.delete();
    }

    public static void resetCache(){
        lastCachedCode = "";
        cachedRecovery = null;
        recoveryCacheLoaded = false;
    }

    public static void saveRecovery(String target, String prompt, String code){
        if(code == null || code.trim().isEmpty()) return;
        File dir = recoveryDir();
        if(dir == null) return;
        long gen = RECOVERY_GEN.incrementAndGet();
        PENDING_OP.set(null);
        String normalized = code.replace("\r\n", "\n").replace('\r', '\n');
        String cleanPrompt = scrubSecrets(prompt);
        synchronized(RECOVERY_IO_LOCK){
            if(gen < RECOVERY_GEN.get()) return;
            if(saveRecoveryToDir(dir, target, cleanPrompt, normalized)){
                lastCachedCode = code;
                cachedRecovery = new RecoverySnapshot(target, cleanPrompt, normalized, System.currentTimeMillis());
                recoveryCacheLoaded = true;
            }
        }
    }

    /** Non-blocking O(1)-RAM coalescing background auto-cache for mid-run and mid-edit snapshots. */
    public static void saveRecoveryAsync(final String target, final String prompt, final String code){
        if(code == null || code.trim().isEmpty()) return;
        if(code.equals(lastCachedCode)) return;
        final File dir = recoveryDir();
        if(dir == null) return;
        long gen = RECOVERY_GEN.get();
        String normalized = code.replace("\r\n", "\n").replace('\r', '\n');
        String cleanPrompt = scrubSecrets(prompt);
        cachedRecovery = new RecoverySnapshot(target, cleanPrompt, normalized, System.currentTimeMillis());
        recoveryCacheLoaded = true;
        enqueueOp(new RecoveryOp(false, gen, dir, target, cleanPrompt, code));
    }

    private static void enqueueOp(RecoveryOp op){
        PENDING_OP.set(op);
        if(DRAIN_SCHEDULED.compareAndSet(false, true)){
            try{
                WRITER.execute(new Runnable(){
                    @Override public void run(){
                        drainLoop();
                    }
                });
            }catch(RuntimeException rejected){
                DRAIN_SCHEDULED.set(false);
            }
        }
    }

    private static void drainLoop(){
        try{
            while(true){
                synchronized(FLUSH_MONITOR){
                    drainInFlight = true;
                }
                RecoveryOp op = PENDING_OP.getAndSet(null);
                if(op == null){
                    DRAIN_SCHEDULED.set(false);
                    if(PENDING_OP.get() != null && DRAIN_SCHEDULED.compareAndSet(false, true)){
                        continue;
                    }
                    return;
                }
                synchronized(RECOVERY_IO_LOCK){
                    if(op.clear){
                        if(op.gen == RECOVERY_GEN.get()){
                            deleteRecoveryFiles(op.dir);
                            lastCachedCode = "";
                        }
                    }else{
                        if(op.gen >= RECOVERY_GEN.get()){
                            String normalized = op.code.replace("\r\n", "\n").replace('\r', '\n');
                            if(saveRecoveryToDir(op.dir, op.target, op.prompt, normalized)){
                                lastCachedCode = op.code;
                            }
                        }
                    }
                }
            }
        }finally{
            synchronized(FLUSH_MONITOR){
                drainInFlight = false;
                FLUSH_MONITOR.notifyAll();
            }
        }
    }

    /** Bounded wait for queued background cache writes (ANR-safe for Android pause()). */
    public static void awaitFlush(long timeoutMs){
        long deadline = System.currentTimeMillis() + Math.max(0L, timeoutMs);
        synchronized(FLUSH_MONITOR){
            while((PENDING_OP.get() != null || drainInFlight)){
                long remaining = deadline - System.currentTimeMillis();
                if(remaining <= 0L) break;
                try{
                    FLUSH_MONITOR.wait(remaining);
                }catch(InterruptedException ignored){
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
    }

    static boolean saveRecoveryToDir(File dir, String target, String prompt, String code){
        if(dir == null || code == null || code.trim().isEmpty()) return false;
        try{
            String normalizedCode = code.replace("\r\n", "\n").replace('\r', '\n');
            writeAtomic(new File(dir, RECOVERY_CODE_FILE), normalizedCode);
            StringBuilder meta = new StringBuilder();
            meta.append("savedAt=").append(System.currentTimeMillis()).append('\n');
            meta.append("codeHash=").append(Hashing.sha256(normalizedCode)).append('\n');
            meta.append("target=").append(singleLine(target, 120)).append('\n');
            meta.append("prompt=").append(singleLine(scrubSecrets(prompt), 300)).append('\n');
            writeAtomic(new File(dir, RECOVERY_META_FILE), meta.toString());
            return true;
        }catch(IOException ignored){
            return false;
        }
    }

    /** O(1) memory-cached read for UI rebuilds; lazily initializes once from disk. */
    public static RecoverySnapshot loadRecoveryCached(){
        if(recoveryCacheLoaded) return cachedRecovery;
        RecoverySnapshot loaded = loadRecovery();
        cachedRecovery = loaded;
        recoveryCacheLoaded = true;
        return loaded;
    }

    public static RecoverySnapshot loadRecovery(){
        synchronized(RECOVERY_IO_LOCK){
            RecoverySnapshot snap = loadRecoveryFromDir(recoveryDir());
            cachedRecovery = snap;
            recoveryCacheLoaded = true;
            return snap;
        }
    }

    static RecoverySnapshot loadRecoveryFromDir(File dir){
        if(dir == null || !dir.isDirectory()) return null;
        File codeFile = new File(dir, RECOVERY_CODE_FILE);
        if(!codeFile.isFile() || !isContainedInDir(dir, codeFile)) return null;
        String code = readFileSafe(codeFile);
        if(code == null || code.trim().isEmpty()) return null;
        String target = "";
        String prompt = "";
        String metaHash = "";
        long savedAt = codeFile.lastModified();
        File metaFile = new File(dir, RECOVERY_META_FILE);
        if(metaFile.isFile() && isContainedInDir(dir, metaFile)){
            String meta = readFileSafe(metaFile);
            if(meta != null){
                for(String line : meta.split("\n")){
                    if(line.startsWith("target=")) target = line.substring(7);
                    else if(line.startsWith("prompt=")) prompt = line.substring(7);
                    else if(line.startsWith("codeHash=")) metaHash = line.substring(9).trim();
                    else if(line.startsWith("savedAt=")){
                        try{ savedAt = Long.parseLong(line.substring(8).trim()); }catch(NumberFormatException ignored){}
                    }
                }
            }
        }
        // Torn-pair guard: if meta hash exists and mismatches latest.mlog, drop stale meta but keep valid code!
        if(!metaHash.isEmpty() && !metaHash.equals(Hashing.sha256(code))){
            target = "";
            prompt = "";
            savedAt = codeFile.lastModified();
        }
        return new RecoverySnapshot(target, prompt, code, savedAt);
    }

    public static void clearRecovery(){
        long gen = RECOVERY_GEN.incrementAndGet();
        lastCachedCode = "";
        cachedRecovery = null;
        recoveryCacheLoaded = true;
        File dir = recoveryDir();
        if(dir == null) return;
        PENDING_OP.set(null);
        synchronized(RECOVERY_IO_LOCK){
            if(gen == RECOVERY_GEN.get()){
                deleteRecoveryFiles(dir);
            }
        }
    }

    private static void deleteRecoveryFiles(File dir){
        if(dir == null) return;
        new File(dir, RECOVERY_CODE_FILE).delete();
        new File(dir, RECOVERY_META_FILE).delete();
        new File(dir, RECOVERY_CODE_FILE + ".bak").delete();
        new File(dir, RECOVERY_META_FILE + ".bak").delete();
    }

    public static String formatTimestamp(long millis){
        if(millis <= 0L) return "";
        return new SimpleDateFormat("MM-dd HH:mm", Locale.ROOT).format(new Date(millis));
    }

    static String scrubSecrets(String text){
        if(text == null || text.isEmpty()) return "";
        String cleaned = SECRET_PATTERN.matcher(text).replaceAll("[redacted]");
        try{
            String key = CopilotSettings.apiKey();
            if(key != null && key.length() >= 8 && cleaned.contains(key)){
                cleaned = cleaned.replace(key, "[redacted]");
            }
        }catch(Throwable ignored){
        }
        return cleaned;
    }

    private static String normalizeFileName(String rawName){
        String base = rawName == null ? "" : rawName.trim();
        if(base.isEmpty()) return defaultDraftName("draft");
        base = base.replace('\\', '/');
        int slash = base.lastIndexOf('/');
        if(slash >= 0) base = base.substring(slash + 1);
        String ext = ".mlog";
        if(base.toLowerCase(Locale.ROOT).endsWith(".mlog")){
            base = base.substring(0, base.length() - 5);
        }else if(base.toLowerCase(Locale.ROOT).endsWith(".txt")){
            base = base.substring(0, base.length() - 4);
            ext = ".txt";
        }
        String safe = sanitizeBaseName(base);
        if(safe.isEmpty()) safe = "draft-" + (System.currentTimeMillis() % 100000L);
        if(RESERVED_WIN_NAME.matcher(safe).matches()) safe = "draft-" + safe;
        if(safe.length() > 64) safe = safe.substring(0, 64);
        return safe + ext;
    }

    private static String sanitizeBaseName(String raw){
        if(raw == null) return "";
        StringBuilder out = new StringBuilder();
        for(int i = 0; i < raw.length(); i++){
            char c = raw.charAt(i);
            if(Character.isLetterOrDigit(c) || c == '_' || c == '-' || c == '.'){
                if(c == '.' && out.length() > 0 && out.charAt(out.length() - 1) == '.') continue;
                out.append(c);
            }else if(c == ' ' || c == '@' || c == ',' || c == ':'){
                if(out.length() > 0 && out.charAt(out.length() - 1) != '-') out.append('-');
            }
        }
        String result = out.toString();
        while(result.startsWith(".") || result.startsWith("-")) result = result.substring(1);
        while(result.endsWith("-") || result.endsWith(".")) result = result.substring(0, result.length() - 1);
        return result;
    }

    private static String singleLine(String text, int maxLen){
        if(text == null) return "";
        String cleaned = text.replace('\r', ' ').replace('\n', ' ').trim();
        return cleaned.length() > maxLen ? cleaned.substring(0, maxLen) : cleaned;
    }

    private static int countLines(String text){
        if(text == null || text.isEmpty()) return 0;
        int lines = 1;
        for(int i = 0; i < text.length(); i++){
            if(text.charAt(i) == '\n') lines++;
        }
        return lines;
    }

    static void writeAtomic(File target, String content) throws IOException{
        File parent = target.getParentFile();
        if(parent != null && !parent.exists()) parent.mkdirs();
        File tmp = new File(parent, target.getName() + "." + System.nanoTime() + ".tmp");
        byte[] bytes = content.getBytes(UTF_8);
        FileOutputStream out = null;
        try{
            out = new FileOutputStream(tmp);
            out.write(bytes);
            out.flush();
            try{ out.getFD().sync(); }catch(IOException ignored){}
        }finally{
            if(out != null){
                try{ out.close(); }catch(IOException ignored){}
            }
        }
        if(tmp.renameTo(target)) return;
        // Safe backup-then-swap fallback for filesystems where renameTo does not overwrite existing target.
        File backup = new File(parent, target.getName() + ".bak");
        if(backup.exists()) backup.delete();
        boolean movedToBackup = target.exists() && target.renameTo(backup);
        if(tmp.renameTo(target)){
            if(movedToBackup) backup.delete();
            return;
        }
        if(movedToBackup && !target.exists()){
            backup.renameTo(target);
        }
        FileOutputStream fallback = null;
        try{
            fallback = new FileOutputStream(target);
            fallback.write(bytes);
            fallback.flush();
            try{ fallback.getFD().sync(); }catch(IOException ignored){}
        }finally{
            if(fallback != null){
                try{ fallback.close(); }catch(IOException ignored){}
            }
            tmp.delete();
            if(backup.exists()) backup.delete();
        }
    }

    private static int countFileLinesSafe(File file){
        FileInputStream in = null;
        try{
            in = new FileInputStream(file);
            byte[] buf = new byte[4096];
            int total = 0;
            int read;
            int lines = 0;
            while((read = in.read(buf)) >= 0){
                int take = Math.min(read, MAX_FILE_BYTES - total);
                for(int i = 0; i < take; i++){
                    if(lines == 0) lines = 1;
                    if(buf[i] == '\n') lines++;
                }
                total += take;
                if(total >= MAX_FILE_BYTES) break;
            }
            return lines;
        }catch(IOException ignored){
            return -1;
        }finally{
            if(in != null){
                try{ in.close(); }catch(IOException ignored){}
            }
        }
    }

    private static String readFileSafe(File file){
        FileInputStream in = null;
        try{
            in = new FileInputStream(file);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int total = 0;
            int read;
            while((read = in.read(buf)) >= 0){
                int take = Math.min(read, MAX_FILE_BYTES - total);
                if(take > 0){
                    out.write(buf, 0, take);
                    total += take;
                }
                if(total >= MAX_FILE_BYTES) break;
            }
            return new String(out.toByteArray(), UTF_8);
        }catch(IOException ignored){
            return null;
        }finally{
            if(in != null){
                try{ in.close(); }catch(IOException ignored){}
            }
        }
    }
}
