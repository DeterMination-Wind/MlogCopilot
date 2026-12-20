package mlogcopilot.ui;

import arc.Core;
import arc.files.Fi;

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

/**
 * Android API 14-safe atomic storage for user-saved MLOG/LogicSugar drafts and automatic crash recovery snapshots.
 * Uses Mindustry's app data directory (no external storage permissions required on Android).
 */
public final class DraftStore{
    private static final Charset UTF_8 = Charset.forName("UTF-8");
    private static final int MAX_FILE_BYTES = 256 * 1024;
    private static final int MAX_LISTED_DRAFTS = 60;
    private static final String RECOVERY_CODE_FILE = "latest.mlog";
    private static final String RECOVERY_META_FILE = "latest.meta";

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

        public RecoverySnapshot(String target, String prompt, String code, long savedAtMillis){
            this.target = target == null ? "" : target;
            this.prompt = prompt == null ? "" : prompt;
            this.code = code == null ? "" : code;
            this.savedAtMillis = savedAtMillis;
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
        try{
            writeAtomic(target, code.replace("\r\n", "\n").replace('\r', '\n'));
            return fileName;
        }catch(IOException error){
            return "ERR:" + (error.getMessage() == null ? "Failed to save draft" : error.getMessage());
        }
    }

    public static List<SavedDraft> listSaved(){
        return listSavedInDir(savedDir());
    }

    static List<SavedDraft> listSavedInDir(File dir){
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
            if(name.endsWith(".tmp")) continue;
            String content = readFileSafe(file);
            if(content == null) continue;
            result.add(new SavedDraft(name, file.lastModified(), countLines(content), content));
        }
        return result;
    }

    public static boolean deleteSaved(String fileName){
        return deleteSavedInDir(savedDir(), fileName);
    }

    static boolean deleteSavedInDir(File dir, String fileName){
        if(dir == null || fileName == null || fileName.isEmpty()) return false;
        if(fileName.indexOf('/') >= 0 || fileName.indexOf('\\') >= 0 || fileName.contains("..")) return false;
        File target = new File(dir, fileName);
        return target.isFile() && target.delete();
    }

    public static void saveRecovery(String target, String prompt, String code){
        saveRecoveryToDir(recoveryDir(), target, prompt, code);
    }

    static void saveRecoveryToDir(File dir, String target, String prompt, String code){
        if(dir == null || code == null || code.trim().isEmpty()) return;
        try{
            String normalizedCode = code.replace("\r\n", "\n").replace('\r', '\n');
            writeAtomic(new File(dir, RECOVERY_CODE_FILE), normalizedCode);
            StringBuilder meta = new StringBuilder();
            meta.append("savedAt=").append(System.currentTimeMillis()).append('\n');
            meta.append("target=").append(singleLine(target, 120)).append('\n');
            meta.append("prompt=").append(singleLine(prompt, 300)).append('\n');
            writeAtomic(new File(dir, RECOVERY_META_FILE), meta.toString());
        }catch(IOException ignored){
        }
    }

    public static RecoverySnapshot loadRecovery(){
        return loadRecoveryFromDir(recoveryDir());
    }

    static RecoverySnapshot loadRecoveryFromDir(File dir){
        if(dir == null || !dir.isDirectory()) return null;
        File codeFile = new File(dir, RECOVERY_CODE_FILE);
        if(!codeFile.isFile()) return null;
        String code = readFileSafe(codeFile);
        if(code == null || code.trim().isEmpty()) return null;
        String target = "";
        String prompt = "";
        long savedAt = codeFile.lastModified();
        File metaFile = new File(dir, RECOVERY_META_FILE);
        if(metaFile.isFile()){
            String meta = readFileSafe(metaFile);
            if(meta != null){
                for(String line : meta.split("\n")){
                    if(line.startsWith("target=")) target = line.substring(7);
                    else if(line.startsWith("prompt=")) prompt = line.substring(7);
                    else if(line.startsWith("savedAt=")){
                        try{ savedAt = Long.parseLong(line.substring(8).trim()); }catch(NumberFormatException ignored){}
                    }
                }
            }
        }
        return new RecoverySnapshot(target, prompt, code, savedAt);
    }

    public static void clearRecovery(){
        File dir = recoveryDir();
        if(dir == null) return;
        new File(dir, RECOVERY_CODE_FILE).delete();
        new File(dir, RECOVERY_META_FILE).delete();
    }

    public static String formatTimestamp(long millis){
        if(millis <= 0L) return "";
        return new SimpleDateFormat("MM-dd HH:mm", Locale.ROOT).format(new Date(millis));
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
        if(safe.length() > 64) safe = safe.substring(0, 64);
        return safe + ext;
    }

    private static String sanitizeBaseName(String raw){
        if(raw == null) return "";
        StringBuilder out = new StringBuilder();
        for(int i = 0; i < raw.length(); i++){
            char c = raw.charAt(i);
            if(Character.isLetterOrDigit(c) || c == '_' || c == '-' || c == '.'){
                out.append(c);
            }else if(c == ' ' || c == '@' || c == ',' || c == ':'){
                if(out.length() > 0 && out.charAt(out.length() - 1) != '-') out.append('-');
            }
        }
        String result = out.toString();
        while(result.startsWith(".") || result.startsWith("-")) result = result.substring(1);
        while(result.endsWith("-")) result = result.substring(0, result.length() - 1);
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
        // Fallback for filesystems where renameTo does not overwrite an existing target.
        if(target.exists() && target.delete() && tmp.renameTo(target)) return;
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
