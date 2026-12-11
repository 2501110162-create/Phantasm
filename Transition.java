package filecode;

import java.awt.Color;
import java.awt.Graphics2D;

/** Fade to black, run an action while the screen is black (e.g. change floor), then fade back in. */
public final class Transition {
    private enum Phase { NONE, OUT, IN }

    // [LESSON: OOP 1 | Encapsulation]
    // Private state; related fields are managed within this class.
    private static final double DURATION = 0.35;
    private Phase phase = Phase.NONE;
    private double t;
    private Runnable atBlack;

    public boolean isBusy() {
        return phase != Phase.NONE;
    }

    /** Starts a fade. `whileBlack` runs exactly once, when the screen is fully dark. Ignored if already fading. */
    public void start(Runnable whileBlack) {
        if (isBusy()) return;
        atBlack = whileBlack;
        phase = Phase.OUT;
        t = 0;
    }

    public void update(double dt) {
        if (phase == Phase.NONE) return;
        t += dt;
        if (t < DURATION) return;
        if (phase == Phase.OUT) {
            if (atBlack != null) atBlack.run();
            phase = Phase.IN;
            t = 0;
        } else {
            phase = Phase.NONE;
        }
    }

    public void draw(Graphics2D g, int w, int h) {
        if (phase == Phase.NONE) return;
        double a = Math.min(1, t / DURATION);
        if (phase == Phase.IN) a = 1 - a;
        g.setColor(new Color(0, 0, 0, (int) (255 * a)));
        g.fillRect(0, 0, w, h);
    }
}
