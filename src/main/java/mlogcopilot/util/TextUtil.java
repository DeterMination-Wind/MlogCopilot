package mlogcopilot.util;

public final class TextUtil{
    private static final String TRUNCATED_SUFFIX = "... [truncated]";

    private TextUtil(){
    }

    public static String limit(String value, int max){
        if(value == null) return "";
        if(max < 1 || value.length() <= max) return value;
        if(max <= TRUNCATED_SUFFIX.length()){
            int cut = max;
            if(cut > 0 && cut < value.length() && Character.isHighSurrogate(value.charAt(cut - 1))){
                cut--;
            }
            return value.substring(0, cut);
        }
        int cut = max - TRUNCATED_SUFFIX.length();
        if(cut > 0 && cut < value.length() && Character.isHighSurrogate(value.charAt(cut - 1))){
            cut--;
        }
        return value.substring(0, Math.max(0, cut)) + TRUNCATED_SUFFIX;
    }

    public static String trimToEmpty(String value){
        return value == null ? "" : value.trim();
    }

    public static String stripCodeFence(String value){
        if(value == null) return "";
        String text = value.trim();
        if(!text.startsWith("```")) return text;
        int firstLine = text.indexOf('\n');
        if(firstLine < 0) return text;
        int end = text.lastIndexOf("```");
        if(end <= firstLine) return text;
        return text.substring(firstLine + 1, end).trim();
    }
}
