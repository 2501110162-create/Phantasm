package filecode;

import java.awt.*;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import javax.imageio.ImageIO;
import javax.swing.JPanel;
import javax.swing.Timer;

/**
 * The opening cutscene (Darkwood-style): black, creeping music, five dark pictures with whispered lines, a cut to black and a car crash.
 * Press P at any time to skip. The panel paints at whatever size it is given, so it fills the whole window.
 *
 * Timeline (seconds):
 *   0 - 5    pure black, the dark music starts
 *   5 - 45   five beats of 8 s, each: one picture + one subtitle (see BEATS)
 *   45       cut to black, the crash sound; after IMPACT_HOLD the intro hands over to the game
 *
 * Files (all under src/assets/):  intro/eyes.png, intro/intro_*.png, audio/intro_dark.wav, audio/car_crash.wav
 */
// [LESSON: OOP 2 | Inheritance]
// Reuses accessible behavior from JPanel; this class specializes that parent type.
public final class IntroSequence extends JPanel {

    /** Called once when the intro is over or skipped. */
    // [LESSON: OOP 4 | Abstraction]
    // Defines a contract that implementing objects must fulfill.
    public interface Finish { void done(boolean skipped); }

    // ------------------------------------------------------------ the script (edit the pictures / lines here)
    // [LESSON: OOP 1 | Encapsulation]
    // Private state; related fields are managed within this class.
    private static final String MUSIC = "/assets/audio/intro_dark.wav";
    private static final String CRASH_SFX = "car_crash";                  // Sound.play looks in /assets/audio/car_crash.wav
    private static final double T_BLACK = 5.0, BEAT = 8.0, T_IMPACT = T_BLACK + 5 * BEAT, IMPACT_HOLD = 2.2;   // 5 s of black, five 8 s beats, then the crash at 45 s

    // the studio logo before everything: black, the logo for about 3 s, black again, then the intro itself
    private static final double LOGO_TOTAL = 5.0, LOGO_IN_AT = 0.7, LOGO_IN = 0.7, LOGO_OUT_AT = 3.9, LOGO_OUT = 0.6;
    private BufferedImage logo;
    private boolean musicStarted;

    private static final class Beat {
        final String image, text;
        final double cap;     // brightest the picture may get (0..1). Low = the whites sink into grey and the whole thing melts into the dark
        Beat(String image, double cap, String text) {
            this.image = image;
            this.cap = cap;
            this.text = text;
        }
    }

    // [LESSON: DSA | Array]
    // BEATS stores indexed Beat data in a fixed-length array.
    private static final Beat[] BEATS = {
        new Beat("/assets/intro/eyes.png", 0.80,           "I see the disappointment and failed expectations in their eyes."),
        new Beat("/assets/intro/intro_reach.png", 0.42,    "As if it were my responsibility to give them what they expect."),
        new Beat("/assets/intro/intro_fight.png", 0.40,    "As if I were the source of all the misery in the family."),
        new Beat("/assets/intro/intro_watchers.png", 0.34, "I have nowhere to hide from them, nowhere to run. They always keep their eyes on me."),
        new Beat("/assets/intro/intro_curtain.png", 0.40,  "Can I just sleep..."),
    };

    // ------------------------------------------------------------ state
    // [LESSON: DSA | ArrayList]
    // Resizable, ordered list.
    private final List<BufferedImage> images = new ArrayList<>();
    private final Random rnd = new Random();
    private Timer timer;
    private long t0;
    private double t;
    private boolean running, crashed;
    private Finish onFinish;

    public IntroSequence() {
        setBackground(Color.BLACK);
        setOpaque(true);
        setFocusable(true);
        addKeyListener(new KeyAdapter() {
            // [LESSON: OOP 3 | Polymorphism]
            // Overrides inherited behavior.
            @Override public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_P) finish(true);
            }
        });
    }

    /** Starts the cutscene; the callback fires when it ends (or is skipped). */
    public void start(Finish onFinish) {
        this.onFinish = onFinish;
        loadImages();
        crashed = false;
        musicStarted = false;
        running = true;
        t = -LOGO_TOTAL;                                                  // t < 0 is the logo; the intro proper starts at t = 0
        t0 = System.nanoTime();
        BackGroundMusic.stop();                                           // the logo is silent
        try (InputStream in = IntroSequence.class.getResourceAsStream("/assets/ui/studio_logo.png")) {
            logo = in == null ? null : ImageIO.read(in);
            if (logo == null) System.err.println("[Intro] missing /assets/ui/studio_logo.png (put it in src/assets/ui/); the logo step shows black");
        } catch (IOException ex) { logo = null; }
        timer = new Timer(16, e -> tick());
        timer.start();
        requestFocusInWindow();
    }

    private void loadImages() {
        if (!images.isEmpty()) return;
        for (Beat b : BEATS) {
            BufferedImage img = null;
            try (InputStream in = IntroSequence.class.getResourceAsStream(b.image)) {
                if (in != null) img = ImageIO.read(in);
                else System.err.println("[Intro] missing picture " + b.image + " (that beat shows black)");
            } catch (IOException ex) {
                System.err.println("[Intro] could not read " + b.image + ": " + ex);
            }
            images.add(img == null ? null : blendIntoDark(img, b.cap));
        }
    }

    /**
     * Makes a picture sit inside the darkness instead of on top of it: converts it to black and white, pulls the
     * brightest whites down to `cap` (so white backgrounds become dim ash), and dissolves the edges into transparency
     * so there is never a hard rectangle against the black screen.
     */
    private static BufferedImage blendIntoDark(BufferedImage src, double cap) {
        int w = src.getWidth(), h = src.getHeight();
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        double feather = 0.16;                                                  // edge fade, as a fraction of each side
        for (int y = 0; y < h; y++) {
            double fy = smooth(Math.min(y, h - 1 - y) / (h * feather));
            for (int x = 0; x < w; x++) {
                int c = src.getRGB(x, y);
                double l = (0.299 * ((c >> 16) & 255) + 0.587 * ((c >> 8) & 255) + 0.114 * (c & 255)) / 255.0;
                l = Math.pow(l, cap < 0.7 ? 1.6 : 1.15) * cap;                  // deepen the mid-tones of the pale pictures
                double fx = smooth(Math.min(x, w - 1 - x) / (w * feather));
                int v = (int) Math.round(255 * l);
                int r = Math.min(255, v + 4), b = Math.max(0, v - 4);          // a faint cold-warm tint so it is not dead grey
                out.setRGB(x, y, ((int) Math.round(255 * fx * fy) << 24) | (r << 16) | (v << 8) | b);
            }
        }
        return out;
    }

    private static double smooth(double u) {
        u = Math.max(0, Math.min(1, u));
        return u * u * (3 - 2 * u);
    }

    // ------------------------------------------------------------ timeline
    private void tick() {
        if (!running) return;
        t = (System.nanoTime() - t0) / 1e9 - LOGO_TOTAL;
        if (t >= 0 && !musicStarted) { musicStarted = true; BackGroundMusic.setVolume(0.8f); BackGroundMusic.play(MUSIC); }   // the music starts under the black after the logo
        if (t >= T_IMPACT && !crashed) {                                  // the cut: music dies, the crash lands on pure black
            crashed = true;
            BackGroundMusic.stop();
            Sound.play(CRASH_SFX, 1.0);
        }
        if (t >= T_IMPACT + IMPACT_HOLD) { finish(false); return; }
        repaint();
    }

    /** Ends the cutscene (also the P key). Stops everything and remembers that it was seen. */
    private void finish(boolean skipped) {
        if (!running) return;
        running = false;
        if (timer != null) timer.stop();
        BackGroundMusic.stop();
        IntroState.markSeen();
        repaint();
        if (onFinish != null) onFinish.done(skipped);
    }

    // ------------------------------------------------------------ drawing
    @Override protected void paintComponent(Graphics g0) {
        super.paintComponent(g0);
        Graphics2D g = (Graphics2D) g0.create();
        int w = getWidth(), h = getHeight();
        g.setColor(Color.BLACK);
        g.fillRect(0, 0, w, h);
        if (running && t < 0) {
            drawLogo(g, t + LOGO_TOTAL, w, h);
        } else if (running && t >= T_BLACK && t < T_IMPACT) {
            int idx = Math.min(BEATS.length - 1, (int) ((t - T_BLACK) / BEAT));
            double local = t - T_BLACK - idx * BEAT;                      // 0..5 inside this beat
            drawPicture(g, images.get(idx), local, w, h);
            drawVignette(g, w, h);
            drawSubtitle(g, BEATS[idx].text, local, w, h);
        }
        g.dispose();
    }

    private void drawLogo(Graphics2D g, double lt, int w, int h) {
        if (logo == null) return;
        double a = Math.min(Math.max(0, (lt - LOGO_IN_AT) / LOGO_IN), Math.max(0, 1 - (lt - LOGO_OUT_AT) / LOGO_OUT));
        if (a <= 0) return;
        int s = (int) (Math.min(w, h) * 0.55);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, (float) Math.min(1, a)));
        g.drawImage(logo, (w - s) / 2, (h - s) / 2, s, s, null);
        g.setComposite(AlphaComposite.SrcOver);
    }

    /** The picture fades in, drifts slowly toward the viewer, trembles a little and fades to black at the end of its beat. */
    private void drawPicture(Graphics2D g, BufferedImage img, double local, int w, int h) {
        if (img == null) return;
        double fade = Math.min(1, local / 0.7) * Math.min(1, (BEAT - local) / 0.6);
        double flicker = 0.93 + 0.07 * rnd.nextDouble();                  // old projector flicker
        double zoom = 1.0 + 0.07 * (local / BEAT);
        double sc = fitScale(img.getWidth(), img.getHeight(), w, h) * zoom;
        int dw = (int) (img.getWidth() * sc), dh = (int) (img.getHeight() * sc);
        int jx = (int) ((rnd.nextDouble() - 0.5) * 3), jy = (int) ((rnd.nextDouble() - 0.5) * 3);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, (float) Math.max(0, Math.min(1, fade * flicker))));
        g.drawImage(img, (w - dw) / 2 + jx, (h - dh) / 2 + jy, dw, dh, null);
        g.setComposite(AlphaComposite.SrcOver);
    }

    /**
     * Scale that never stretches: cover the window (crop the overflow) unless that would crop too much,
     * then fit it inside and leave black bars.
     */
    private static double fitScale(int iw, int ih, int w, int h) {
        double cover = Math.max(w / (double) iw, h / (double) ih);
        double contain = Math.min(w / (double) iw, h / (double) ih);
        return cover / contain <= 1.45 ? cover : contain;
    }

    private void drawVignette(Graphics2D g, int w, int h) {
        RadialGradientPaint v = new RadialGradientPaint(new Point(w / 2, h / 2), Math.max(w, h) * 0.75f,
                new float[] { 0.2f, 1f }, new Color[] { new Color(0, 0, 0, 70), new Color(0, 0, 0, 250) });
        g.setPaint(v);
        g.fillRect(0, 0, w, h);
    }

    /** Pale serif line near the bottom, wrapped to 80% of the width, fading in and out. */
    private void drawSubtitle(Graphics2D g, String text, double local, int w, int h) {
        double a = Math.min(1, Math.max(0, (local - 0.4) / 0.6)) * Math.min(1, Math.max(0, (BEAT - 0.1 - local) / 0.5));
        if (a <= 0) return;
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        Font font = GameFonts.whisper(Math.max(24, Math.min(54, h / 19)));
        g.setFont(font);
        FontMetrics fm = g.getFontMetrics();
        List<String> lines = wrap(text, fm, (int) (w * 0.8));
        int lh = fm.getHeight(), y = h - (int) (h * 0.09) - (lines.size() - 1) * lh;
        for (String ln : lines) {
            int x = (w - fm.stringWidth(ln)) / 2;
            g.setColor(new Color(0, 0, 0, (int) (200 * a)));
            for (int dx = -2; dx <= 2; dx++) for (int dy = -2; dy <= 2; dy++) g.drawString(ln, x + dx, y + dy);   // outline for legibility
            g.setColor(new Color(228, 222, 208, (int) (255 * a)));
            g.drawString(ln, x, y);
            y += lh;
        }
    }

    private static List<String> wrap(String text, FontMetrics fm, int maxW) {
        List<String> out = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : text.split(" ")) {
            String test = line.length() == 0 ? word : line + " " + word;
            if (fm.stringWidth(test) > maxW && line.length() > 0) { out.add(line.toString()); line = new StringBuilder(word); }
            else line = new StringBuilder(test);
        }
        if (line.length() > 0) out.add(line.toString());
        return out;
    }
}
