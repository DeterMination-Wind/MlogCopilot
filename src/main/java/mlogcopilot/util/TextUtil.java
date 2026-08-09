package mlogcopilot.util;

public final class TextUtil{
    private TextUtil(){
    }

    public static String limit(String value, int max){
        if(value == null) return "";
        if(max < 1 || value.length() <= max) return value;
        return value.substring(0, Math.max(0, max - 18)) + "... [truncated]";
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
