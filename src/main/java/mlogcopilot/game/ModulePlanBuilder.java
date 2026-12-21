package mlogcopilot.game;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public final class ModulePlanBuilder{
    public ModulePlan build(GameSnapshot snapshot, int x1, int y1, int x2, int y2){
        List<ProcessorSnapshot> selected = new ArrayList<ProcessorSnapshot>();
        int minX = Math.min(x1, x2), maxX = Math.max(x1, x2), minY = Math.min(y1, y2), maxY = Math.max(y1, y2);
        if(snapshot != null){
            for(ProcessorSnapshot processor : snapshot.processors){
                if(processor.x >= minX && processor.x <= maxX && processor.y >= minY && processor.y <= maxY && processor.code.trim().length() == 0){
                    selected.add(processor);
                }
            }
        }
        Collections.sort(selected, new Comparator<ProcessorSnapshot>(){
            @Override public int compare(ProcessorSnapshot a, ProcessorSnapshot b){
                if(a.y != b.y) return a.y < b.y ? -1 : 1;
                if(a.x != b.x) return a.x < b.x ? -1 : 1;
                return a.id < b.id ? -1 : (a.id > b.id ? 1 : 0);
            }
        });
        List<ModulePlan.ModuleEntry> entries = new ArrayList<ModulePlan.ModuleEntry>();
        Set<String> links = new LinkedHashSet<String>();
        List<String> warnings = new ArrayList<String>();
        for(ProcessorSnapshot processor : selected){
            List<String> names = processor.linkNames();
            links.addAll(names);
            entries.add(new ModulePlan.ModuleEntry(processor.id, processor.x, processor.y, "", processor.codeHash, Collections.<String>emptyList(), Collections.<String>emptyList(), names));
            if(names.isEmpty()) warnings.add("Processor " + processor.x + "," + processor.y + " has no existing links");
        }
        boolean partial = snapshot != null && snapshot.multiplayer && entries.size() > 1;
        if(partial) warnings.add("Multiplayer writes are requests per processor and may partially succeed");
        return new ModulePlan("module-" + minX + "-" + minY + "-" + maxX + "-" + maxY, entries, Collections.<String>emptyList(), new ArrayList<String>(links), warnings, 0, partial);
    }
}
