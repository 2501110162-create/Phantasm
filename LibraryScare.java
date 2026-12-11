package filecode;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.Random;

/** Full-screen ghost face shown when the Phantasm catches you in the library before the chase is over (src/assets/sprites/scary_face.png). */
public final class LibraryScare {
    // [LESSON: OOP 1 | Encapsulation]
    // Private state; related fields are managed within this class.
    private static final double LEN = 2.2;
    private BufferedImage img;
    private boolean loaded;
    private double t = -1;
    private final Random rnd = new Random();

    public boolean active() {
        return t >= 0 && t < LEN;
    }
    public boolean started() {
        return t >= 0;
    }
    public void reset() {
        t = -1;
    }

    public void start() {
        if (t >= 0) return;
        t = 0;
        Sound.play("scream", 1.0);
    }

    public void update(double dt) {
        if (t >= 0 && t < LEN) t += dt;
    }

    public void draw(Graphics2D g, int w, int h) {
        if (!active()) return;
        if (!loaded) { loaded = true; img = Cabinet.loadSprite("/assets/sprites/scary_face.png"); }
        double k = t / LEN;
        float a = (float) Math.min(1, t / 0.08) * (k > 0.8 ? (float) ((1 - k) / 0.2) : 1f);   // slams in, fades out
        Composite old = g.getComposite();
        g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, a));
        g.setColor(new Color(10, 10, 14));
        g.fillRect(0, 0, w, h);
        double zoom = 1.0 + 0.35 * k;
        int dw = (int) (w * zoom), dh = (int) (h * zoom);
        int sx = (int) ((rnd.nextDouble() - 0.5) * 24 * (1 - k)), sy = (int) ((rnd.nextDouble() - 0.5) * 24 * (1 - k));
        if (img != null) g.drawImage(img, (w - dw) / 2 + sx, (h - dh) / 2 + sy, dw, dh, null);
        else { g.setColor(new Color(220, 225, 235)); g.fillOval(w / 2 - 120, h / 2 - 160, 240, 320); }
        g.setComposite(old);
    }
}
