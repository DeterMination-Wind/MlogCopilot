package mlogcopilot.game;

public final class TileSnapshot{
    public final int x;
    public final int y;
    public final String floor;
    public final String overlay;
    public final String block;
    public final String team;
    public final BuildingSnapshot building;

    public TileSnapshot(int x, int y, String floor, String overlay, String block, String team, BuildingSnapshot building){
        this.x = x;
        this.y = y;
        this.floor = floor == null ? "" : floor;
        this.overlay = overlay == null ? "" : overlay;
        this.block = block == null ? "" : block;
        this.team = team == null ? "" : team;
        this.building = building;
    }
}
