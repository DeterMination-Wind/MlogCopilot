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
            if(!line.isInstruction() || line.tokens.size() < 2) continue;
            String op = line.tokens.get(0);
            if("getlink".equals(op) || "set".equals(op) || "ulocate".equals(op) || "uradar".equals(op) || "radar".equals(op)){
                if("getlink".equals(op) || "set".equals(op)) dynamic.add(line.tokens.get(1));
                else if("ulocate".equals(op) && line.tokens.size() >= 8) dynamic.add(line.tokens.get(7));
                else if(("uradar".equals(op) || "radar".equals(op)) && line.tokens.size() >= 7) dynamic.add(line.tokens.get(6));
            }
        }
        for(MlogLexer.Line line : source.lines){
            if(!line.isInstruction()) continue;
            String op = line.tokens.get(0);
            String kind;
            int pos;
            if("printflush".equals(op)){
                kind = "message"; pos = 1;
            }else if("drawflush".equals(op)){
                kind = "display"; pos = 1;
            }else if("read".equals(op) || "write".equals(op)){
                kind = "memory-or-processor"; pos = 2;
            }else if("getlink".equals(op)){
                kind = "dynamic"; pos = 1;
            }else if("control".equals(op)){
                kind = "building"; pos = 2;
            }else if("sensor".equals(op)){
                kind = "building"; pos = 2;
            }else if("radar".equals(op)){
                kind = "turret"; pos = 5;
            }else{
                continue;
            }
            if(line.tokens.size() <= pos) continue;
            String name = line.tokens.get(pos);
            if(name.startsWith("@") || name.startsWith("\"")) continue;
            // For generic building/turret operands, only report when it looks like a linked building name (e.g. vault1, duo2)
            // and is not a locally assigned dynamic variable.
            if(("building".equals(kind) || "turret".equals(kind)) && (dynamic.contains(name) || !name.matches("[a-zA-Z_][a-zA-Z0-9_-]*[0-9]"))) continue;
            if(!visited.add(kind + "/" + name)) continue;
            String type = links.get(name);
            String status = "unverified";
            if("dynamic".equals(kind) || (type == null && dynamic.contains(name))){
                status = "runtime";
            }else if(type != null && !type.isEmpty()){
                boolean matches;
                if("message".equals(kind)) matches = type.contains("message");
                else if("display".equals(kind)) matches = type.contains("display");
                else if("memory-or-processor".equals(kind)){
                    matches = type.contains("memory") || type.contains("processor") || type.contains("cell") || type.contains("bank");
                }else{
                    matches = true;
                }
                status = matches ? "declared" : "conflict";
            }
            uses.add(new Use(line, name, kind, status, type == null ? "" : type));
        }
        return uses;
    }
}
