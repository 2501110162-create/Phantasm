package filecode;

import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.Properties;

/**
 * The storyline told like the end of a movie: black screen, the words rise slowly, fade in at the bottom and out at the top,
 * and the last line comes to rest in the middle. It plays by itself after the hospital ending, and the pause menu's
 * Storyline button replays it (that button is unlocked for good once you have seen the ending; see markUnlocked()).
 * ENTER, SPACE or ESC skips it.
 */
public final class StorylineRoll {
    // [LESSON: OOP 1 | Encapsulation]
    // Private state; related fields are managed within this class.
    private static final double SPEED = 22;            // pixels per second: slow, like credits
    private static final double HOLD = 5.0;            // seconds the last words stay before it closes

    // "#" = big title, "##" = chapter heading, "" = a gap, anything else = a line of the story
    // [LESSON: DSA | Array]
    // TEXT stores indexed String data in a fixed-length array.
    private static final String[] TEXT = {
        "#PHANTASM", "", "A story about fear", "", "", "",
        "##I. THE FALL", "",
        "It began with rain, and headlights, and a road that was not there.",
        "The last thing she remembered was the sound,",
        "and her family's voices calling her name.", "",
        "Then she woke in a manor made of silence.", "", "", "",
        "##II. THE MANOR", "",
        "Iron doors. Cabinets with something waiting inside.",
        "Keys hidden where no one should hide them.", "",
        "Something hummed in the dark and followed the sound of her steps.",
        "It had no name she knew. She called it the Phantasm.", "", "", "",
        "##III. THE PLANKS", "",
        "The floor was gone, one plank short of the other side.",
        "To cross it she had to trust the dark,", "and leap.", "", "", "",
        "##IV. THE LIBRARY", "",
        "A maze of books, a diary, and a vault that opened only for the right words.",
        "When the time ran out, the Phantasm came running.", "", "", "",
        "##V. AUTOPHOBIA", "",
        "Not every monster hunts.",
        "Autophobia, the fear of being alone, never touched her.",
        "It only screamed, so she would remember she was alone.", "", "", "",
        "##VI. THE HOSPITAL", "",
        "At the end of the maze: gold light, and a room that smelled of medicine.",
        "Her mother and father at the bedside. The machines, beeping.", "",
        "The Phantasm ran her down the corridor,",
        "and every cabinet she toppled only bought her a breath.", "",
        "\"You were never chasing me. You were me.\"", "", "", "",
        "##VII. THE END OF RUNNING", "",
        "\"...I'm tired of running. I'm afraid.", "And that's allowed.\"", "",
        "Light. Real light. It stings.",
        "Mom. Dad. It's really you this time.", "",
        "\"...I'm awake.\"", "", "", "", "", "",
        "##VIII. WHAT THE DARK TAUGHT HER", "",
        "Fear never really leaves.",
        "It waits at every dead end and in every dark room,",
        "and it only grows when you keep running from it.", "",
        "Courage was never about being unafraid.",
        "It was turning around, flashlight shaking,",
        "to face the thing that had followed her all along.", "",
        "Hardships will come your way, too.",
        "Some will be louder than any monster.",
        "You will not always feel ready.", "",
        "But you can be afraid and still take the next step.",
        "You can fall, and still stand up.",
        "Face it. Breathe. Keep walking.",
        "The light is waiting on the other side.", "", "", "", "", "",
        "##CREDITS", "",
        "*Vaughn Aram A. Autentico", "Lead Programmer & Gameplay Engineer", "",
        "*Carlos Miguel M. Garcia", "Artist & Audio/QA Specialist", "",
        "*Brent Jian O. Magadan", "Game Designer & Level/UI Builder", "", "", "", "", "",
        "#THE END", "", "Thank you for playing"
    };

    private boolean active, auto;
    private double y, clock, holdT;
    private double contentH;

    public boolean active() {
        return active;
    }
    public void skip() {
        active = false;
    }

    /** auto = true when it plays after the ending (no one pressed a button). */
    public void start(boolean auto) {
        this.auto = auto;
        active = true;
        y = auto ? -60 : 0;
        clock = 0;
        holdT = 0;
        contentH = 0;
    }

    // ------------------------------------------------------------ "unlocked once the game was finished"
    private static File file() {
        return new File(new File(System.getProperty("user.home"), ".phantasm"), "story.properties");
    }

    public static boolean isUnlocked() {
        try (FileInputStream in = new FileInputStream(file())) {
            Properties p = new Properties();
            p.load(in);
            return "true".equals(p.getProperty("unlocked"));
        } catch (Exception e) { return false; }
    }

    /** Locks the storyline again (called when the game starts and when the window is closed: unlock it with ` then U, or by finishing the game). */
    public static void lock() {
        try {
            File f = file();
            if (f.exists()) f.delete();
        } catch (Exception e) { /* nothing to do */ }
    }

    public static void markUnlocked() {
        try {
            File f = file();
            f.getParentFile().mkdirs();
            Properties p = new Properties();
            p.setProperty("unlocked", "true");
            try (FileOutputStream out = new FileOutputStream(f)) { p.store(out, "Phantasm: storyline unlocked"); }
        } catch (Exception e) { /* not saving is harmless */ }
    }

    // ------------------------------------------------------------ run + draw
    public void update(double dt) {
        if (!active) return;
        clock += dt;
        if (contentH <= 0) return;                                  // not measured yet (first draw)
        if (y < contentH) y += SPEED * dt;                          // contentH = where the last line rests (set in draw)
        else { holdT += dt; if (holdT >= HOLD) active = false; }
    }

    public void draw(Graphics2D g, int w, int h) {
        if (!active) return;
        Object aa = g.getRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(Color.BLACK);
        g.fillRect(0, 0, w, h);
        SmokeOverlay.draw(g, w, h, 0.12f);                          // a little drifting smoke behind the words
        if (auto && clock < 4) {                                    // after the ending the white light slowly fades into the dark
            g.setColor(new Color(255, 252, 240, (int) (255 * (1 - clock / 4))));
            g.fillRect(0, 0, w, h);
        }

        // lay the lines out top to bottom starting below the screen; y scrolls them up
        double cy = h + 40 - y;
        double total = 0;
        for (String raw : TEXT) {
            boolean title = raw.startsWith("#") && !raw.startsWith("##");
            boolean head = raw.startsWith("##");
            boolean name = raw.startsWith("*");
            String s = raw.replace("#", "").replace("*", "");
            double lineH = s.isEmpty() ? 26 : title ? 84 : head ? 52 : name ? 40 : 34;
            double mid = cy + lineH / 2;
            if (!s.isEmpty() && mid > -60 && mid < h + 60) {
                Font f = title ? GameFonts.ui(60) : head ? GameFonts.ui(30) : name ? GameFonts.text(26) : GameFonts.text(21);
                g.setFont(f);
                FontMetrics fm = g.getFontMetrics();
                double edge = Math.min(mid, h - mid);               // distance to the nearest top/bottom edge
                double a = Math.max(0, Math.min(1, edge / 110.0));  // fades in from the bottom, out at the top
                Color c = title ? new Color(215, 205, 175) : head ? new Color(170, 60, 50) : name ? new Color(235, 220, 170) : new Color(205, 200, 190);
                g.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), (int) (255 * a)));
                g.drawString(s, (w - fm.stringWidth(s)) / 2, (int) (cy + lineH * 0.7));
            }
            cy += lineH;
            total += lineH;
        }
        contentH = total + h / 2.0 + 23;                            // scroll until the final line sits in the middle of the screen
        g.setFont(GameFonts.text(14));
        g.setColor(new Color(110, 105, 100, (int) (150 * Math.min(1, clock / 2))));
        String hint = "ENTER / SPACE / ESC to skip";
        g.drawString(hint, w - g.getFontMetrics().stringWidth(hint) - 18, h - 16);
        if (aa != null) g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, aa);
    }
}
