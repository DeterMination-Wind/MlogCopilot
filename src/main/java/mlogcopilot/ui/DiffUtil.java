package mlogcopilot.ui;

/** Line-aligned diff. Bound the matrix to stay smooth on mobile heap budgets. */
public final class DiffUtil{
    private static final long MAX_DP_CELLS = 250_000L;

    private DiffUtil(){}

    public static String unified(String before, String after){
        String[] a = lines(before), b = lines(after);
        StringBuilder out = new StringBuilder("--- current\n+++ proposed\n");
        int start = 0, n = a.length, m = b.length;
        while(start < n && start < m && a[start].equals(b[start])){
            out.append(' ').append(a[start++]).append('\n');
        }
        while(n > start && m > start && a[n-1].equals(b[m-1])){ n--; m--; }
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
            if(i < n && j < m && a[i].equals(b[j])){
                out.append(' ').append(a[i++]);
                j++;
            }else if(i < n && (j == m || match == null || match[k + width] >= match[k + 1])){
                out.append('-').append(a[i++]);
            }else{
                out.append('+').append(b[j++]);
            }
            out.append('\n');
        }
        while(n < a.length) out.append(' ').append(a[n++]).append('\n');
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
