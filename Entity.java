package filecode;

import java.awt.Graphics2D;
import java.awt.geom.Rectangle2D;

/**
 * Abstract base class of everything that lives in the world (Player, Monster).
 * ENCAPSULATION: position, health and facing are private; subclasses and the rest of
 * the game use validated getters/mutators only.
 * ABSTRACTION: subclasses decide how they update and draw.
 */
// [LESSON: OOP 4 | Abstraction]
// Defines a shared base type; concrete subclasses supply required behavior.
public abstract class Entity {

    /** The four facing directions used by the sprite sheets. */
    public enum Direction {
        DOWN(0, 1), UP(0, -1), LEFT(-1, 0), RIGHT(1, 0);   // order = row order inside the sprite atlas

        public final int dx, dy;
        Direction(int dx, int dy) {
            this.dx = dx;
            this.dy = dy;
        }
    }

    // [LESSON: OOP 1 | Encapsulation]
    // Private position fields; callers use methods rather than changing coordinates directly.
    private double x, y;             // feet position in world pixels

    // [LESSON: OOP 1 | Encapsulation]
    // Private state; related fields are managed within this class.
    private double speed;            // pixels per second
    private int health;
    private final int maxHealth;
    private Direction facing = Direction.DOWN;
    private final double hitW, hitH; // collision box, anchored at the feet

    protected Entity(double x, double y, double speed, int maxHealth, double hitW, double hitH) {
        this.x = x;
        this.y = y;
        this.speed = speed;
        this.maxHealth = maxHealth;
        this.health = maxHealth;
        this.hitW = hitW;
        this.hitH = hitH;
    }

    // ---- behaviour every entity must provide (polymorphism) ----
    // [LESSON: OOP 4 | Abstraction]
    // Defines required subclass behavior.
    public abstract void update(double dt, CollisionMap map);

    public abstract void draw(Graphics2D g2);

    // ---- shared, reusable behaviour ----
    /** Moves by (dx,dy) pixels, resolving each axis separately so entities slide along walls. */
    // [LESSON: OOP 2 | Inheritance]
    // Shared collision movement available to subclasses; resolves horizontal and vertical movement separately.
    protected void moveWithCollision(CollisionMap map, double dx, double dy) {
        if (dx != 0 && map.isBoxFree(x + dx - hitW / 2, y - hitH, hitW, hitH)) x += dx;
        if (dy != 0 && map.isBoxFree(x - hitW / 2, y + dy - hitH, hitW, hitH)) y += dy;
    }

    // [LESSON: OOP 1 | Encapsulation]
    // Validates damage, clamps health to zero and triggers the death hook.
    public void takeDamage(int amount) {
        if (amount <= 0 || !isAlive()) return;
        health = Math.max(0, health - amount);
        if (health == 0) onDeath();
    }

    // [LESSON: OOP 3 | Polymorphism]
    // Optional death hook that a subclass may override.
    protected void onDeath() {
        /* hook for subclasses */
    }

    public boolean isAlive() {
        return health > 0;
    }
    public Rectangle2D.Double getHitbox() {
        return new Rectangle2D.Double(x - hitW / 2, y - hitH, hitW, hitH);
    }

    public double getX() {
        return x;
    }
    public double getY() {
        return y;
    }

    // [LESSON: OOP 1 | Encapsulation]
    // Provides a controlled entry point for setting position; this setter does not validate collisions.
    public void setPosition(double x, double y) {
        this.x = x;
        this.y = y;
    }
    public double getSpeed() {
        return speed;
    }
    protected void setSpeed(double speed) {
        this.speed = Math.max(0, speed);
    }
    public int getHealth() {
        return health;
    }
    public int getMaxHealth() {
        return maxHealth;
    }
    public Direction getFacing() {
        return facing;
    }
    protected void setFacing(Direction d) {
        if (d != null) facing = d;
    }
    public int getTileCol() {
        return (int) Math.floor(x / GameMap.TILE);
    }
    public int getTileRow() {
        return (int) Math.floor((y - hitH / 2) / GameMap.TILE);
    }   // tile under the middle of the hitbox

    /** Depth sort key (feet Y): entities lower on the screen are drawn in front. */
    public double getSortY() {
        return y;
    }
}
