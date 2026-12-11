package filecode;

import java.awt.Point;
import java.awt.Rectangle;
import java.awt.geom.Rectangle2D;

/**
 * A stair/door zone (in TILE coordinates) that carries the player to another map when E is pressed.
 * Immutable: a portal is just data (where it is, where it leads, what the prompt says).
 */
public final class Portal {
    // [LESSON: OOP 1 | Encapsulation]
    // Private state; related fields are managed within this class.
    private final Rectangle zone;       // tile coordinates: col, row, width, height
    private final int targetMapId;
    private final Point arriveTile;
    private final String prompt;

    public Portal(Rectangle zone, int targetMapId, Point arriveTile, String prompt) {
        this.zone = zone;
        this.targetMapId = targetMapId;
        this.arriveTile = arriveTile;
        this.prompt = prompt;
    }

    public Rectangle getZone() {
        return zone;
    }
    public int getTargetMapId() {
        return targetMapId;
    }
    public Point getArriveTile() {
        return arriveTile;
    }
    public String getPrompt() {
        return prompt;
    }

    /** True if the entity's hitbox (world pixels) overlaps this portal. */
    public boolean touches(Rectangle2D box) {
        int t = GameMap.TILE;
        return new Rectangle2D.Double(zone.x * t, zone.y * t, zone.width * t, zone.height * t).intersects(box);
    }
}
