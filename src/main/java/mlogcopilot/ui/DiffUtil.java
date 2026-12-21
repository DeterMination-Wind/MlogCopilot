package mlogcopilot.ui;

/** Line-aligned diff. Bound matrix and output size to stay smooth on mobile heap budgets. */
public final class DiffUtil{
    private static final long MAX_DP_CELLS = 250_000L;
    private static final int MAX_INPUT_LINES = 4000;
    private static final int MAX_OUTPUT_CHARS = 256 * 1024;

    private DiffUtil(){}

    public static String unified(String before, String after){
        String[] a = lines(before), b = lines(after);
        boolean inputTruncated = false;
        if(a.length > MAX_INPUT_LINES){
            String[] capped = new String[MAX_INPUT_LINES];
            System.arraycopy(a, 0, capped, 0, MAX_INPUT_LINES);
            a = capped;
            inputTruncated = true;
        }
        if(b.length > MAX_INPUT_LINES){
            String[] capped = new String[MAX_INPUT_LINES];
            System.arraycopy(b, 0, capped, 0, MAX_INPUT_LINES);
            b = capped;
            inputTruncated = true;
        }
        StringBuilder out = new StringBuilder("--- current\n+++ proposed\n");
        int start = 0, n = a.length, m = b.length;
        while(start < n && start < m && a[start].equals(b[start])){
            if(!appendLine(out, ' ', a[start++])) return finishTruncated(out);
        }
        while(n > start && m > start && a[n - 1].equals(b[m - 1])){ n--; m--; }
        int count = n - start, width = m - start + 1;
        int[] match = count > 0 && width > 1 && (count + 1L) * width <= MAX_DP_CELLS ? new int[(count + 1) * width] : null;
        if(match != null){
            for(int i = n - 1; i >= start; i--){
                for(int j = m - 1; j >= start; j--){
                    int k = (i - start) * width + j - start;
                    match[k] = a[i].equals(b[j]) ? 1 + match[k + width + 1] : Math.max(match[k + 1], match[k + width]);
                }
            }
        }
        int i = start, j = start;
        while(i < n || j < m){
            int k = (i - start) * width + j - start;
            boolean ok;
            if(i < n && j < m && a[i].equals(b[j])){
                ok = appendLine(out, ' ', a[i++]);
                j++;
            }else if(i < n && (j == m || match == null || match[k + width] >= match[k + 1])){
                ok = appendLine(out, '-', a[i++]);
            }else{
                ok = appendLine(out, '+', b[j++]);
            }
            if(!ok) return finishTruncated(out);
        }
        while(n < a.length){
            if(!appendLine(out, ' ', a[n++])) return finishTruncated(out);
        }
        if(inputTruncated){
            out.append("... (diff truncated)\n");
        }
        return out.toString();
    }

    private static boolean appendLine(StringBuilder out, char prefix, String line){
        if(out.length() + line.length() + 2 > MAX_OUTPUT_CHARS){
            return false;
        }
        out.append(prefix).append(line).append('\n');
        return true;
    }

    private static String finishTruncated(StringBuilder out){
        out.append("... (diff truncated)\n");
        return out.toString();
    }

    private static String[] lines(String value){
        if(value == null || value.isEmpty()) return new String[0];
        String normalized = value.replace("\r\n", "\n").replace('\r', '\n');
        // The vanilla canvas appends one trailing newline to its saved program.
        if(normalized.endsWith("\n")) normalized = normalized.substring(0, normalized.length() - 1);
        return normalized.split("\n", -1);
    }
}
