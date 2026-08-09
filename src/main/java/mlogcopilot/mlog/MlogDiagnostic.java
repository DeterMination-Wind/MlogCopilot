package mlogcopilot.mlog;

public final class MlogDiagnostic{
    public enum Severity{
        INFO,
        WARNING,
        ERROR
    }

    public final Severity severity;
    public final int line;
    public final int column;
    public final String message;

    public MlogDiagnostic(Severity severity, int line, int column, String message){
        this.severity = severity == null ? Severity.INFO : severity;
        this.line = Math.max(0, line);
        this.column = Math.max(0, column);
        this.message = message == null ? "" : message;
    }

    @Override
    public String toString(){
        String location = line <= 0 ? "" : (line + ":" + Math.max(1, column) + " ");
        return severity + " " + location + message;
    }
}
