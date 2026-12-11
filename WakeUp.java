package filecode;

import java.awt.*;
import java.util.Random;

/**
 * "Struggling to wake up": after the intro the game starts under black eyelids that flutter open
 * (a few false starts, a flicker, then wide open). Pure overlay: GamePanel draws it above everything and
 * keeps the player frozen while active().
 */
public final class WakeUp {
    /** {time, openness}: 0 = shut, 1 = fully open. Linear steps are smoothed when drawn. */
    // [LESSON: OOP 1 | Encapsulation]
    // Private state; related fields are managed within this class.
    // [LESSON: DSA | 2D array]
    // KEYS stores indexed double data in nested arrays.
    private static final double[][] KEYS = {
        {0.0, 0.0}, {0.8, 0.0}, {1.1, 0.22}, {1.45, 0.02}, {2.0, 0.38}, {2.3, 0.05}, {3.0, 0.5}, {3.3, 0.15},
        {4.0, 0.78}, {4.4, 0.5}, {5.0, 0.95}, {5.6, 1.0}
    };
    private static final double LENGTH = 5.6;

    private final Random rnd = new Random();
    private double t = LENGTH + 1;

    public void start() {
        t = 0;
    }
    public boolean active() {
        return t < LENGTH;
    }
    public void update(double dt) {
        if (t < LENGTH) t += dt;
    }

    private double openness() {
        for (int i = 1; i < KEYS.length; i++) {
            if (t <= KEYS[i][0]) {
                double u = (t - KEYS[i - 1][0]) / (KEYS[i][0] - KEYS[i - 1][0]);
                u = u * u * (3 - 2 * u);                                           // smoothstep
                return KEYS[i - 1][1] + (KEYS[i][1] - KEYS[i - 1][1]) * u;
            }
        }
        return 1;
    }

    public void draw(Graphics2D g, int w, int h) {
        if (!active()) return;
        double o = openness();
        o = Math.max(0, Math.min(1, o + (rnd.nextDouble() - 0.5) * 0.06 * (1 - o)));    // tiny trembling
        Composite old = g.getComposite();
        Paint oldPaint = g.getPaint();

        // blur of sleep: everything dims and washes toward a dark red-brown
        g.setColor(new Color(8, 2, 2, (int) (255 * Math.min(1, (1 - o) * 0.75 + (o < 0.01 ? 0.25 : 0)))));
        g.fillRect(0, 0, w, h);

        // two eyelids closing from the top and bottom, with a soft edge
        int lid = (int) ((1 - o) * h / 2.0), soft = Math.max(30, h / 8);
        if (lid > 0) {
            g.setColor(Color.BLACK);
            g.fillRect(0, 0, w, lid);
            g.fillRect(0, h - lid, w, lid);
            GradientPaint top = new GradientPaint(0, lid, new Color(0, 0, 0, 255), 0, lid + soft, new Color(0, 0, 0, 0));
            GradientPaint bot = new GradientPaint(0, h - lid, new Color(0, 0, 0, 255), 0, h - lid - soft, new Color(0, 0, 0, 0));
            g.setPaint(top);
            g.fillRect(0, lid, w, soft);
            g.setPaint(bot);
            g.fillRect(0, h - lid - soft, w, soft);
        }
        // fully open at the end: leave a vignette that fades last
        if (t > 4.4) {
            float a = (float) Math.max(0, 0.5 * (LENGTH - t) / (LENGTH - 4.4));
            RadialGradientPaint v = new RadialGradientPaint(new Point(w / 2, h / 2), Math.max(w, h) * 0.7f,
                    new float[] { 0.4f, 1f }, new Color[] { new Color(0, 0, 0, 0), new Color(0, 0, 0, (int) (255 * a)) });
            g.setPaint(v);
            g.fillRect(0, 0, w, h);
        }
        g.setPaint(oldPaint);
        g.setComposite(old);
    }
}
