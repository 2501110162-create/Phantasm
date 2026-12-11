package filecode;

import java.awt.AlphaComposite;
import java.awt.Composite;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.Random;

/**
 * The Darkwood-style scare: the moment a hunting monster gets too close, a pale ghost face appears over the whole screen
 * at once, stays for about a second, then fades out - and the screen shakes hard for 3 seconds. GamePanel calls trigger()
 * (once per monster, see updateScare there). The picture (assets/sprites/scary_face.png) is transparent where it is dark,
 * so the game stays visible through it.
 */
public final class ScareFace {
    // ---------------------------------------------------------------- knobs
    // [LESSON: OOP 1 | Encapsulation]
    // Private state; related fields are managed within this class.
    private static final double HOLD = 1.0, FADE = 0.6;        // the face is fully there for HOLD seconds, then fades out over FADE
    private static final double SHAKE_TIME = 3.0, SHAKE_FADE = 0.5;   // hard shake for 3 s (it eases off in the last half second)
    private static final double SHAKE_PIXELS = 20;             // how far the screen jumps at full strength
    private static final double MAX_ALPHA = 0.85;               // strongest the face ever gets (1 = solid)
    private static final String STING = "jumpscare_flashlight";

    private BufferedImage face;
    private boolean loaded;
    private double t = -1;                                      // seconds since the scare started (< 0 = not running)
    private final Random rnd = new Random();

    public void reset() {
        t = -1;
    }

    /** The scare happens now. */
    public void trigger() {
        t = 0;
        Sound.play(STING, 1.0);
    }

    public void update(double dt) { if (t >= 0) { t += dt; if (t > SHAKE_TIME) t = -1; } }

    // ---------------------------------------------------------------- screen shake (GamePanel offsets the whole picture by this)
    private double shakeStrength() {
        if (t < 0) return 0;
        return t < SHAKE_TIME - SHAKE_FADE ? 1.0 : Math.max(0, (SHAKE_TIME - t) / SHAKE_FADE);
    }
    public boolean shaking() {
        return t >= 0;
    }
    public double shakeX() {
        return (rnd.nextDouble() * 2 - 1) * SHAKE_PIXELS * shakeStrength();
    }
    public double shakeY() {
        return (rnd.nextDouble() * 2 - 1) * SHAKE_PIXELS * shakeStrength();
    }

    // ---------------------------------------------------------------- the face (screen space)
    public void draw(Graphics2D g, int w, int h) {
        if (t < 0 || t > HOLD + FADE) return;
        if (!loaded) { loaded = true; face = Cabinet.loadSprite("/assets/sprites/scary_face.png"); }
        if (face == null) return;
        double a = t <= HOLD ? 1.0 : 1.0 - (t - HOLD) / FADE;                 // instant, then fades
        a *= MAX_ALPHA * (0.92 + 0.08 * Math.sin(t * 40));                    // a little flicker
        double zoom = 1.0 + 0.12 * Math.max(0, 1 - t / 0.3) + 0.04 * Math.min(1, t / HOLD);   // lunges at you, then creeps closer
        int dw = (int) (w * zoom), dh = (int) (h * zoom);
        int ox = (int) ((w - dw) / 2.0 + (rnd.nextDouble() - 0.5) * 12);
        int oy = (int) ((h - dh) / 2.0 + (rnd.nextDouble() - 0.5) * 12);
        Composite old = g.getComposite();
        Object interp = g.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, (float) Math.max(0, Math.min(1, a))));
        g.drawImage(face, ox, oy, dw, dh, null);
        g.setComposite(old);
        if (interp != null) g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, interp);
    }
}
