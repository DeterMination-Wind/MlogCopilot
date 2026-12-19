package mlogcopilot.mlog;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** MlogCli LinkReport (GPLv3), adapted for one focused processor and its live link types. */
public final class LinkReport{
    private LinkReport(){
    }

    public static final class Use{
        public final MlogLexer.Line line;
        public final String name, kind, status, actual;

        private Use(MlogLexer.Line line, String name, String kind, String status, String actual){
            this.line = line;
            this.name = name;
            this.kind = kind;
            this.status = status;
            this.actual = actual;
        }
    }

    /** A use is a requirement, never proof that the processor actually has the named connection. */
    public static List<Use> inspect(MlogLexer.Source source, Map<String, String> links){
        List<Use> uses = new ArrayList<>();
        Set<String> visited = new HashSet<>();
        Set<String> dynamic = new HashSet<>();
        for(MlogLexer.Line line : source.lines){
            if(line.tokens.size() > 1 && "getlink".equals(line.tokens.get(0))) dynamic.add(line.tokens.get(1));
        }
        for(MlogLexer.Line line : source.lines){
            if(!line.isInstruction()) continue;
            String kind = switch(line.tokens.get(0)){
                case "printflush" -> "message";
                case "drawflush" -> "display";
                case "read", "write" -> "memory-or-processor";
                case "getlink" -> "dynamic";
                default -> "";
            };
            int pos = kind.equals("memory-or-processor") ? 2 : 1;
            if(kind.isEmpty() || line.tokens.size() <= pos) continue;
            String name = line.tokens.get(pos);
            if(!visited.add(kind + "/" + name)) continue;
            String type = links.get(name);
            String status = "unverified";
            if(kind.equals("dynamic") || (type == null && dynamic.contains(name))){
                status = "runtime";
            }else if(type != null && !type.isEmpty()){
                boolean matches = switch(kind){
                    case "message" -> type.contains("message");
                    case "display" -> type.contains("display");
                    default -> type.contains("memory") || type.contains("processor") ||
                        type.contains("cell") || type.contains("bank");
                };
                status = matches ? "declared" : "conflict";
            }
            uses.add(new Use(line, name, kind, status, type == null ? "" : type));
        }
        return uses;
    }
}
