package filecode;

/**
 * A sound made in the world (footsteps, mostly). Noises are what monsters react to:
 * running makes a big noise, crouching a tiny one. A Noise is an immutable position and radius
 * plus a short lifetime so the debug view can draw the expanding ring.
 */
public final class Noise {
    // [LESSON: OOP 1 | Encapsulation]
    // Private state; related fields are managed within this class.
    private static final double LIFETIME = 0.6;

    private final double x, y, radius;
    private double age;

    public Noise(double x, double y, double radius) {
        this.x = x;
        this.y = y;
        this.radius = radius;
    }

    public double getX() {
        return x;
    }
    public double getY() {
        return y;
    }
    public double getRadius() {
        return radius;
    }

    /** True if a listener standing at (px,py) is inside the noise radius. */
    public boolean reaches(double px, double py) {
        return Math.hypot(px - x, py - y) <= radius;
    }

    public void update(double dt) {
        age += dt;
    }
    public boolean isExpired() {
        return age >= LIFETIME;
    }

    /** 0 = just made, 1 = faded out (used to animate the debug ring). */
    public double getProgress() {
        return Math.min(1, age / LIFETIME);
    }
}
