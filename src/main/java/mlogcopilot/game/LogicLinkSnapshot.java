package mlogcopilot.game;

public final class LogicLinkSnapshot{
    public final int index;
    public final int x;
    public final int y;
    public final String name;
    public final String targetBlock;
    public final String targetTeam;
    public final boolean valid;

    public LogicLinkSnapshot(int index, int x, int y, String name, String targetBlock, String targetTeam, boolean valid){
        this.index = index;
        this.x = x;
        this.y = y;
        this.name = name == null ? "" : name;
        this.targetBlock = targetBlock == null ? "" : targetBlock;
        this.targetTeam = targetTeam == null ? "" : targetTeam;
        this.valid = valid;
    }
}
