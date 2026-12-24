package mlogcopilot.game;

public final class UnitSnapshot{
    public final int id;
    public final String type;
    public final String typeLocalizedName;
    public final String team;
    public final float x;
    public final float y;
    public final float health;

    public UnitSnapshot(int id, String type, String team, float x, float y, float health){
        this(id, type, "", team, x, y, health);
    }

    public UnitSnapshot(int id, String type, String typeLocalizedName, String team, float x, float y, float health){
        this.id = id;
        this.type = type == null ? "" : type;
        this.typeLocalizedName = typeLocalizedName == null ? "" : typeLocalizedName;
        this.team = team == null ? "" : team;
        this.x = x;
        this.y = y;
        this.health = health;
    }
}
