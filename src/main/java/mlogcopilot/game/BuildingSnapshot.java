package mlogcopilot.game;

public final class BuildingSnapshot{
    public final int id;
    public final int x;
    public final int y;
    public final String block;
    public final String team;
    public final float health;
    public final float maxHealth;
    public final boolean enabled;
    public final String configuration;

    public BuildingSnapshot(int id, int x, int y, String block, String team, float health, float maxHealth, boolean enabled, String configuration){
        this.id = id;
        this.x = x;
        this.y = y;
        this.block = block == null ? "" : block;
        this.team = team == null ? "" : team;
        this.health = health;
        this.maxHealth = maxHealth;
        this.enabled = enabled;
        this.configuration = configuration == null ? "" : configuration;
    }
}
