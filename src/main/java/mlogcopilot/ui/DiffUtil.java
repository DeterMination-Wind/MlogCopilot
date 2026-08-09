package mlogcopilot.ui;

public final class DiffUtil{
    private DiffUtil(){
    }

    public static String unified(String before, String after){
        String[] oldLines = lines(before);
        String[] newLines = lines(after);
        StringBuilder result = new StringBuilder();
        result.append("--- current\n+++ proposed\n");
        int count = Math.max(oldLines.length, newLines.length);
        for(int i = 0; i < count; i++){
            if(i < oldLines.length && i < newLines.length && oldLines[i].equals(newLines[i])) result.append(' ').append(oldLines[i]).append('\n');
            else{
                if(i < oldLines.length) result.append('-').append(oldLines[i]).append('\n');
                if(i < newLines.length) result.append('+').append(newLines[i]).append('\n');
            }
        }
        return result.toString();
    }

    private static String[] lines(String value){
        return (value == null ? "" : value.replace("\r\n", "\n").replace('\r', '\n')).split("\n", -1);
    }
}
