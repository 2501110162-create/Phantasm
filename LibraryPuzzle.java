package filecode;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import javax.imageio.ImageIO;

/**
 * The puzzle of the library maze (everything about it lives here; GamePanel only forwards a few calls).
 *
 *   1. Four familiar books (school / science / world / roots) lie in dead ends of the maze. Reading one shows a page with
 *      a row of four beads: lit = 1, dark = 0. That is a 4-bit binary number, one digit of the vault code.
 *   2. The diary (another dead end, not too far from the start) explains how to read the beads and in which order the books go.
 *   3. The vault sits in a far dead end. Type the four digits: it opens, the tape recording is inside, the alarm wakes
 *      the library, and the exit doors at the top of the maze open.
 *   4. Walk out of the maze through the exit.
 *
 * The cipher is one method (bitsFor), so the binary code is easy to change later. Tile positions below match the
 * generated library003.tmj (a 36x36 maze: 2-tile corridors, 1-tile shelf walls).
 */
public final class LibraryPuzzle {
    /** What the puzzle needs from the game. GamePanel implements it with its own toast / dialogue / noise / sound. */
    // [LESSON: OOP 4 | Abstraction]
    // Defines a contract that implementing objects must fulfill.
    public interface Host {
        void toast(String text);
        void say(String... lines);
        void noise(double x, double y, double radiusPx);
        void flag(String name);
        void sound(String name, double volume);
        /** true = the monster(s) of this map hunt the player relentlessly, false = back to normal behaviour. */
        void hunt(boolean on);
    }

    // [LESSON: OOP 1 | Encapsulation]
    // Private state; related fields are managed within this class.
    private static final int T = 50;

    // ------------------------------------------------------------------ layout (tiles) - generated together with library003.tmj
    public static final Point SPAWN_TILE = new Point(17, 32);
    public static final Rectangle LADDER_ZONE = new Rectangle(17, 33, 2, 1);        // the ladder down to the hatch of floor 2
    public static final Rectangle EXIT_ZONE = new Rectangle(29, 0, 2, 1);           // outside: the way out of the library

    // [LESSON: DSA | 2D array]
    // DOORWAY stores indexed int data in nested arrays.
    private static final int[][] DOORWAY = {{29, 1}, {30, 1}};                       // the exit doors (solid until the vault opens)

    // [LESSON: DSA | 2D array]
    // VAULT_SOLID stores indexed int data in nested arrays.
    private static final int[][] VAULT_SOLID = {{14, 5}, {15, 5}};

    // [LESSON: DSA | Array]
    // VAULT_AT stores indexed double data in a fixed-length array.
    private static final double[] VAULT_AT = {15.0, 5.5};

    // [LESSON: DSA | Array]
    // VAULT_OPENING stores indexed int data in a fixed-length array.
    private static final int[] VAULT_OPENING = {0, 1};                               // the alcove of the vault opens to the south

    // [LESSON: DSA | Array]
    // DIARY_AT stores indexed double data in a fixed-length array.
    private static final double[] DIARY_AT = {11.5, 33.0};
    // one spot per book, in the order school, science, world, roots
    // [LESSON: DSA | 2D array]
    // BOOK_AT stores indexed double data in nested arrays.
    private static final double[][] BOOK_AT = {{30.0, 24.5}, {3.0, 20.5}, {2.5, 3.0}, {33.0, 33.5}};

    // ------------------------------------------------------------------ the books
    // [LESSON: DSA | Array]
    // BOOK_SPRITE stores indexed String data in a fixed-length array.
    private static final String[] BOOK_SPRITE = {"item_book_school", "item_book_science", "item_book_world", "item_book_root"};

    // [LESSON: DSA | Array]
    // BOOK_TITLE stores indexed String data in a fixed-length array.
    private static final String[] BOOK_TITLE = {"The Scholar's Path", "Principles of Physics", "Atlas of the World", "Mathematics, Vol. 3"};

    // [LESSON: DSA | Array]
    // BOOK_SHORT stores indexed String data in a fixed-length array.
    private static final String[] BOOK_SHORT = {"School", "Science", "World", "Roots"};

    // [LESSON: DSA | Array]
    // BOOK_NAME stores indexed String data in a fixed-length array.
    private static final String[] BOOK_NAME = {"blue book", "red book", "green book", "purple book"};

    // [LESSON: DSA | Array]
    // BOOK_COLOR stores indexed Color data in a fixed-length array.
    private static final Color[] BOOK_COLOR = {new Color(70, 105, 170), new Color(170, 60, 70), new Color(60, 140, 85), new Color(125, 80, 170)};

    // [LESSON: DSA | 2D array]
    // BOOK_TEXT stores indexed String data in nested arrays.
    private static final String[][] BOOK_TEXT = {
        {"Dad wrote 'VALEDICTORIAN' on my bedroom door in marker, the week I started school.",
         "Every grade was a signature on a contract I never agreed to."},
        {"Mom checked my homework before I did. She called it helping.",
         "Whenever I got stuck she sighed, and the sigh was worse than any answer I got wrong."},
        {"I traced the roads out of town with my finger. They never asked where I wanted to go.",
         "They only asked what I was going to be."},
        {"One hundred. That was the only number I was allowed to bring home.",
         "Everything below it was 'a disappointment', and I learned to hear it before they said it."}};

    // [LESSON: DSA | Array]
    // DIARY_TEXT stores indexed String data in a fixed-length array.
    private static final String[] DIARY_TEXT = {
        "They read this diary too, so I hide it where they never look: here, in the library.",
        "Mother taught me to count on beads when I was small. 8, 4, 2, 1. A lit bead is a one, a dark bead is a zero. Add up the lit ones.",
        "My lessons always went in the same order: school, then science, then the world... and last of all, the roots.",
        "I locked my tape in the vault. Four numbers, hidden in the four books they gave me. They never read past the covers."};

    // [LESSON: DSA | Array]
    // TAPE_LINES stores indexed String data in a fixed-length array.
    private static final String[] TAPE_LINES = {
        "...Click. The tape recorder hisses. My own voice, much younger.",
        "'Mom checks my bag every night. Dad reads my messages out loud at the table. 'We're only worried about you.''",
        "'So I tell them I'm studying at the library. It is the only door they never lock.'",
        "'I walk out the back, past the clock tower, and I lie in the grass. Just sky. Nobody watching.'",
        "'For one hour a day, I'm not their son... I'm not their daughter. I'm just me.'",
        "The vault alarm shrieks. The whole library heard it... and the exit doors slam shut!",
        "Something is coming for me. I can't stop. I have to run a full lap around the library until the doors let go!"};

    // [LESSON: DSA | Array]
    // LAP_DONE_LINES stores indexed String data in a fixed-length array.
    private static final String[] LAP_DONE_LINES = {"A heavy clunk echoes from the front. The exit doors have unlocked!", "Go. Go. GO!"};

    // ------------------------------------------------------------------ state
    private enum Mode { NONE, PAGE, NOTEBOOK, KEYPAD, OPENING }

    // [LESSON: DSA | Array]
    // MODAL_KEYS stores indexed int data in a fixed-length array.
    public static final int[] MODAL_KEYS = {
        java.awt.event.KeyEvent.VK_0, java.awt.event.KeyEvent.VK_1, java.awt.event.KeyEvent.VK_2, java.awt.event.KeyEvent.VK_3,
        java.awt.event.KeyEvent.VK_4, java.awt.event.KeyEvent.VK_5, java.awt.event.KeyEvent.VK_6, java.awt.event.KeyEvent.VK_7,
        java.awt.event.KeyEvent.VK_8, java.awt.event.KeyEvent.VK_9,
        java.awt.event.KeyEvent.VK_NUMPAD0, java.awt.event.KeyEvent.VK_NUMPAD1, java.awt.event.KeyEvent.VK_NUMPAD2,
        java.awt.event.KeyEvent.VK_NUMPAD3, java.awt.event.KeyEvent.VK_NUMPAD4, java.awt.event.KeyEvent.VK_NUMPAD5,
        java.awt.event.KeyEvent.VK_NUMPAD6, java.awt.event.KeyEvent.VK_NUMPAD7, java.awt.event.KeyEvent.VK_NUMPAD8,
        java.awt.event.KeyEvent.VK_NUMPAD9, java.awt.event.KeyEvent.VK_BACK_SPACE, java.awt.event.KeyEvent.VK_ENTER,
        java.awt.event.KeyEvent.VK_E, java.awt.event.KeyEvent.VK_ESCAPE, java.awt.event.KeyEvent.VK_SPACE, java.awt.event.KeyEvent.VK_B};

    // [LESSON: DSA | Array]
    // code stores indexed int data in a fixed-length array.
    private final int[] code = new int[4];

    // [LESSON: DSA | Array]
    // bookFound stores indexed boolean data in a fixed-length array.
    private final boolean[] bookFound = new boolean[4];
    private boolean diaryFound, vaultOpen, exitOpen;

    // ---- the vault chase: after the vault opens the exit stays sealed until the player has run to all four corners of the library
    /** Tile centres of the four corner cells of the maze (the lap checkpoints), any order. */
    // [LESSON: DSA | 2D array]
    // LAP_AT stores indexed double data in nested arrays.
    public static final double[][] LAP_AT = {{3.0, 3.0}, {33.0, 3.0}, {33.0, 33.0}, {3.0, 33.0}};
    private static final double LAP_RADIUS = 1.9 * 50;

    // [LESSON: DSA | Array]
    // lapHit stores indexed boolean data in a fixed-length array.
    private final boolean[] lapHit = new boolean[4];
    private boolean lapActive, huntOn;
    private double sealedHint = 3;
    private CollisionMap col;
    private Mode mode = Mode.NONE;
    private int pageBook = -1;                    // 0..3 = a book, 4 = the diary
    private final StringBuilder entry = new StringBuilder();
    private String keypadMsg = "";
    private double shake, openT, clock;

    // [LESSON: DSA | Array]
    // afterClose stores indexed String data in a fixed-length array.
    private String[] afterClose;                  // lines said once a page is closed

    private enum Kind { NONE, BOOK, DIARY, VAULT }
    private Kind targetKind = Kind.NONE;
    private int targetIdx;

    // [LESSON: DSA | Array]
    // bookImg stores indexed BufferedImage data in a fixed-length array.
    private final BufferedImage[] bookImg = new BufferedImage[4];
    private final BufferedImage diaryImg, vaultImg;

    public LibraryPuzzle(Random rng) {
        for (int i = 0; i < 4; i++) code[i] = 1 + rng.nextInt(9);          // 0001 .. 1001
        for (int i = 0; i < 4; i++) bookImg[i] = sprite(BOOK_SPRITE[i]);
        diaryImg = sprite("item_diary");
        vaultImg = sprite("item_vault");
        System.out.println("[Library] vault code = " + code[0] + code[1] + code[2] + code[3]);
    }

    /** The binary cipher: one digit becomes four beads (8 4 2 1). Change this one method to change the whole puzzle. */
    static String bitsFor(int digit) {
        StringBuilder sb = new StringBuilder();
        for (int w = 8; w >= 1; w /= 2) sb.append((digit & w) != 0 ? '1' : '0');
        return sb.toString();
    }

    public String codeString() {
        return "" + code[0] + code[1] + code[2] + code[3];
    }

    /** Call once the map's collision exists (the tmj already marks the exit doors and the vault as solid). */
    public void attach(CollisionMap collision) {
        this.col = collision;
    }

    /** Things the player must be able to find in the dark: {x, y, glowRadius} in pixels (unfound books and diary, vault, ladder, open exit). */
    public List<double[]> beacons() {
        // [LESSON: DSA | ArrayList]
        // Resizable, ordered list.
        List<double[]> l = new ArrayList<>();
        for (int i = 0; i < BOOK_AT.length; i++) if (!bookFound[i]) l.add(new double[] {BOOK_AT[i][0] * T, BOOK_AT[i][1] * T, 85});
        if (!diaryFound) l.add(new double[] {DIARY_AT[0] * T, DIARY_AT[1] * T, 85});
        l.add(new double[] {VAULT_AT[0] * T + VAULT_OPENING[0] * 10, VAULT_AT[1] * T + VAULT_OPENING[1] * 10, 120});
        l.add(new double[] {(LADDER_ZONE.x + LADDER_ZONE.width / 2.0) * T, (LADDER_ZONE.y + 0.5) * T, 95});
        if (exitOpen) l.add(new double[] {(EXIT_ZONE.x + EXIT_ZONE.width / 2.0) * T, (EXIT_ZONE.y + 0.5) * T, 130});
        return l;
    }

    /** Tiles the story items must stay away from. */
    public List<Point> spots() {
        List<Point> l = new ArrayList<>();
        for (double[] b : BOOK_AT) l.add(new Point((int) b[0], (int) b[1]));
        l.add(new Point((int) DIARY_AT[0], (int) DIARY_AT[1]));
        l.add(new Point((int) VAULT_AT[0], (int) VAULT_AT[1] + 1));
        l.add(new Point(SPAWN_TILE.x, SPAWN_TILE.y));
        return l;
    }

    /** CONTINUE after the maze was finished: everything found, the vault open, the exit doors open. */
    public void restoreSolved() {
        java.util.Arrays.fill(bookFound, true);
        diaryFound = true;
        vaultOpen = true;
        exitOpen = true;
        java.util.Arrays.fill(lapHit, true);
        mode = Mode.NONE;
        if (col != null) for (int[] d : DOORWAY) col.setSolid(d[0], d[1], false);
    }

    public boolean modal() {
        return mode != Mode.NONE;
    }
    public boolean exitOpen() {
        return exitOpen;
    }
    public boolean lapActive() {
        return lapActive && !exitOpen;
    }
    public int lapCount() {
        int n = 0;
        for (boolean b : lapHit) if (b) n++;
        return n;
    }
    /** Identity of the thing E would act on right now (null = nothing), for the interaction lock. */
    public String targetKey() {
        return targetKind == Kind.NONE ? null : "lib:" + targetKind + ":" + targetIdx;
    }
    public int booksFound() {
        int n = 0;
        for (boolean b : bookFound) if (b) n++;
        return n;
    }
    public boolean anythingFound() {
        return diaryFound || booksFound() > 0;
    }

    // ------------------------------------------------------------------ targets
    /** Call every frame (also while a page is open). px, py = the player's position (feet). */
    public void update(double dt, double px, double py) {
        clock += dt;
        if (shake > 0) shake -= dt;
        if (mode == Mode.OPENING) {
            openT += dt;
            if (openT >= 2.2) finishOpening();
        }
        updateLap(dt, px, py);
        targetKind = Kind.NONE;
        if (mode != Mode.NONE) return;
        double cx = px, cy = py - 20, best = Double.MAX_VALUE;
        int ptc = (int) Math.floor(px / T), ptr = (int) Math.floor((py - 8) / T);
        for (int i = 0; i < 4; i++) {
            if (bookFound[i]) continue;
            best = consider(Kind.BOOK, i, BOOK_AT[i][0], BOOK_AT[i][1], 70, cx, cy, ptc, ptr, best, 0, 0);
        }
        if (!diaryFound) best = consider(Kind.DIARY, 0, DIARY_AT[0], DIARY_AT[1], 70, cx, cy, ptc, ptr, best, 0, 0);
        consider(Kind.VAULT, 0, VAULT_AT[0], VAULT_AT[1], 92, cx, cy, ptc, ptr, best, VAULT_OPENING[0], VAULT_OPENING[1]);
    }

    private double consider(Kind k, int idx, double tx, double ty, double reach, double cx, double cy, int ptc, int ptr, double best, int ox, int oy) {
        double d = Math.hypot(tx * T - cx, ty * T - cy);
        if (d > reach || d >= best) return best;
        if (col != null) {                                         // no reaching through a shelf
            int stc = (int) Math.floor(tx) + ox, str = (int) Math.floor(ty) + oy;
            if (!col.hasLineOfSight(ptc, ptr, stc, str)) return best;
        }
        targetKind = k;
        targetIdx = idx;
        return d;
    }

    private void updateLap(double dt, double px, double py) {
        if (lapActive && !exitOpen) {
            double cx = px, cy = py - 20;
            for (int i = 0; i < 4; i++) {
                if (lapHit[i]) continue;
                if (Math.hypot(cx - LAP_AT[i][0] * T, cy - LAP_AT[i][1] * T) <= LAP_RADIUS) {
                    lapHit[i] = true;
                    if (lastHost != null) {
                        lastHost.toast("Lap " + lapCount() + "/4");
                    }
                }
            }
            if (lapCount() >= 4) {
                exitOpen = true;                                       // full lap: the doors unlock
                if (col != null) for (int[] d : DOORWAY) col.setSolid(d[0], d[1], false);
                if (lastHost != null) { lastHost.flag("lap_done"); lastHost.say(LAP_DONE_LINES); }
            } else {
                sealedHint -= dt;
                double hx = (EXIT_ZONE.x + EXIT_ZONE.width / 2.0) * T, hy = (EXIT_ZONE.y + 1.5) * T;
                if (sealedHint <= 0 && Math.hypot(px - hx, py - hy) < 3.2 * T && lastHost != null) {
                    sealedHint = 7;
                    lastHost.toast("The doors are sealed. Lap " + lapCount() + "/4: run to every corner of the library.");
                }
            }
        }
        if (exitOpen && huntOn && lastHost != null && EXIT_ZONE.contains(px / T, (py - 8) / T)) {
            huntOn = false;                                            // made it out: the hunt ends
            lastHost.hunt(false);
        }
    }

    public boolean hasTarget() {
        return targetKind != Kind.NONE;
    }

    public String prompt() {
        switch (targetKind) {
            case BOOK: return "Take the " + BOOK_NAME[targetIdx];
            case DIARY: return "Pick up the diary";
            case VAULT: return vaultOpen ? "The vault is empty" : "Open the vault";
            default: return null;
        }
    }

    /** E on a target. Returns true if something happened. */
    public boolean interact(Host h) {
        lastHost = h;
        switch (targetKind) {
            case BOOK:
                bookFound[targetIdx] = true;
                pageBook = targetIdx;
                mode = Mode.PAGE;
                h.sound("page_turn", 0.8);
                h.toast("A familiar book (" + booksFound() + "/4). Press B to open your notebook.");
                if (booksFound() == 4) {
                    h.flag("books_found");
                    afterClose = new String[] {"That's all four. Each one ends with the same little row of beads.", "Four numbers... the vault must be somewhere in here."};
                }
                return true;
            case DIARY:
                diaryFound = true;
                pageBook = 4;
                mode = Mode.PAGE;
                h.sound("page_turn", 0.8);
                h.toast("My diary. Press B to open your notebook.");
                return true;
            case VAULT:
                if (vaultOpen) { h.say("Empty. Just dust, and the outline of a cassette."); return true; }
                mode = Mode.KEYPAD;
                entry.setLength(0);
                keypadMsg = "";
                return true;
            default:
                return false;
        }
    }

    public void openNotebook() {
        if (mode == Mode.NONE && anythingFound()) mode = Mode.NOTEBOOK;
    }

    /** A key was pressed while a page / the notebook / the keypad is open. */
    public void key(int vk, Host h) {
        lastHost = h;
        if (mode == Mode.OPENING) return;
        boolean close = vk == java.awt.event.KeyEvent.VK_ESCAPE;
        if (mode == Mode.PAGE) {
            if (close || vk == java.awt.event.KeyEvent.VK_E || vk == java.awt.event.KeyEvent.VK_ENTER || vk == java.awt.event.KeyEvent.VK_SPACE) {
                mode = Mode.NONE;
                h.sound("page_turn", 0.5);
                if (afterClose != null) { h.say(afterClose); afterClose = null; }
            }
        } else if (mode == Mode.NOTEBOOK) {
            if (close || vk == java.awt.event.KeyEvent.VK_B || vk == java.awt.event.KeyEvent.VK_E || vk == java.awt.event.KeyEvent.VK_ENTER) mode = Mode.NONE;
        } else if (mode == Mode.KEYPAD) {
            if (close) { mode = Mode.NONE; return; }
            if (vk == java.awt.event.KeyEvent.VK_BACK_SPACE) { if (entry.length() > 0) entry.setLength(entry.length() - 1); keypadMsg = ""; return; }
            int digit = digitOf(vk);
            if (digit >= 0) {
                if (entry.length() < 4) { entry.append(digit); h.sound("vault_key", 0.7); keypadMsg = ""; }
                return;
            }
            if (vk == java.awt.event.KeyEvent.VK_ENTER) {
                if (entry.length() < 4) { keypadMsg = "Four digits."; return; }
                if (entry.toString().equals(codeString())) {
                    vaultOpen = true;
                    mode = Mode.OPENING;
                    openT = 0;
                    h.sound("vault_open", 1.0);
                } else {
                    h.sound("vault_wrong", 0.9);
                    keypadMsg = "WRONG CODE";
                    shake = 0.5;
                    entry.setLength(0);
                    h.noise(VAULT_AT[0] * T, VAULT_AT[1] * T, 7 * T);          // the lock buzzes: something listens
                }
            }
        }
    }

    private static int digitOf(int vk) {
        if (vk >= java.awt.event.KeyEvent.VK_0 && vk <= java.awt.event.KeyEvent.VK_9) return vk - java.awt.event.KeyEvent.VK_0;
        if (vk >= java.awt.event.KeyEvent.VK_NUMPAD0 && vk <= java.awt.event.KeyEvent.VK_NUMPAD9) return vk - java.awt.event.KeyEvent.VK_NUMPAD0;
        return -1;
    }

    private Host lastHost;

    private void finishOpening() {
        mode = Mode.NONE;
        lapActive = true;                                              // the exit stays SEALED (the doorway is still solid)
        huntOn = true;
        java.util.Arrays.fill(lapHit, false);
        sealedHint = 3;
        if (lastHost != null) {
            lastHost.flag("vault_open");
            lastHost.hunt(true);                                       // relentless pursuit across the whole map
            lastHost.noise(VAULT_AT[0] * T, VAULT_AT[1] * T, 16 * T);         // the alarm wakes the whole library
            lastHost.say(TAPE_LINES);
        }
    }

    // ------------------------------------------------------------------ world drawing (map space, under the entities)
    public void draw(Graphics2D g, double clk) {
        Object aa = g.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        drawLadder(g);
        if (vaultImg != null) {
            int sz = 82, cx = (int) (VAULT_AT[0] * T) + VAULT_OPENING[0] * 10, cy = (int) (VAULT_AT[1] * T) + VAULT_OPENING[1] * 10;
            g.drawImage(vaultImg, cx - sz / 2, cy - sz / 2 - 4, sz, sz, null);
            if (vaultOpen) {                                       // the door stands ajar: a dark slit with a faint glow
                g.setColor(new Color(0, 0, 0, 200));
                g.fillRect(cx - 14, cy - 22, 28, 40);
                g.setColor(new Color(255, 200, 90, 90));
                g.drawRect(cx - 14, cy - 22, 28, 40);
            }
        } else {
            g.setColor(new Color(90, 90, 95));
            g.fillRect((int) (VAULT_AT[0] * T) - 40, (int) (VAULT_AT[1] * T) - 30, 80, 60);
        }
        for (int i = 0; i < 4; i++) if (!bookFound[i]) drawItem(g, bookImg[i], BOOK_AT[i][0], BOOK_AT[i][1], 40, 40, clk, BOOK_COLOR[i]);
        if (!diaryFound) drawItem(g, diaryImg, DIARY_AT[0], DIARY_AT[1], 32, 44, clk, new Color(200, 150, 90));
        if (exitOpen) drawDaylight(g, clk);
        if (lapActive && !exitOpen) drawLapMarkers(g, clk);
        if (aa != null) g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, aa);
    }

    private void drawLapMarkers(Graphics2D g, double clk) {
        for (int i = 0; i < 4; i++) {
            int x = (int) (LAP_AT[i][0] * T), y = (int) (LAP_AT[i][1] * T);
            double pulse = 0.5 + 0.5 * Math.sin(clk * 4 + i);
            boolean hit = lapHit[i];
            Color c = hit ? new Color(90, 200, 120) : new Color(220, 60, 50);
            g.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), hit ? 50 : (int) (50 + 60 * pulse)));
            int r = (int) (30 + (hit ? 0 : 6 * pulse));
            g.fillOval(x - r, y - r, 2 * r, 2 * r);
            g.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), 190));
            g.drawOval(x - r, y - r, 2 * r, 2 * r);
        }
    }

    private void drawItem(Graphics2D g, BufferedImage img, double tx, double ty, int w, int h, double clk, Color glow) {
        double bob = Math.sin(clk * 2.2 + tx) * 2.0;
        int cx = (int) (tx * T), cy = (int) (ty * T + bob);
        double pulse = 0.5 + 0.5 * Math.sin(clk * 3 + ty);
        for (int k = 3; k >= 1; k--) {                              // a soft halo, so a dead end is worth a look
            g.setColor(new Color(glow.getRed(), glow.getGreen(), glow.getBlue(), (int) ((8 + 10 * pulse) * (4 - k))));
            g.fillOval(cx - 12 * k - w / 2 + 8, cy - 9 * k - h / 2 + 12, w + 8 * k, h / 2 + 10 * k);
        }
        g.setColor(new Color(0, 0, 0, 90));
        g.fillOval(cx - w / 2 + 4, cy + h / 2 - 6, w - 8, 9);
        if (img != null) g.drawImage(img, cx - w / 2, cy - h / 2, w, h, null);
        else { g.setColor(glow); g.fillRect(cx - w / 2, cy - h / 2, w, h); }
    }

    private void drawLadder(Graphics2D g) {
        int x = LADDER_ZONE.x * T, y = LADDER_ZONE.y * T, w = LADDER_ZONE.width * T, h = LADDER_ZONE.height * T;
        g.setColor(new Color(6, 4, 3));
        g.fillRect(x + 8, y + 4, w - 16, h - 8);                    // the opening in the floor
        g.setColor(new Color(110, 78, 46));
        g.setStroke(new BasicStroke(3f));
        g.drawRect(x + 8, y + 4, w - 16, h - 8);
        g.setColor(new Color(150, 108, 64));
        g.fillRect(x + w / 2 - 22, y + 4, 4, h - 8);                // rails
        g.fillRect(x + w / 2 + 18, y + 4, 4, h - 8);
        for (int r = 0; r < 4; r++) g.fillRect(x + w / 2 - 22, y + 9 + r * 10, 44, 3);   // rungs
    }

    private void drawDaylight(Graphics2D g, double clk) {
        int x = EXIT_ZONE.x * T, y = EXIT_ZONE.y * T, w = EXIT_ZONE.width * T;
        double pulse = 0.5 + 0.5 * Math.sin(clk * 3);
        g.setColor(new Color(255, 248, 215, 255));
        g.fillRect(x, y, w, T);                                      // outside: bright sky
        g.setColor(new Color(255, 240, 190, (int) (225 + 25 * pulse)));
        g.fillRect(x + 2, y + T, w - 4, T - 6);                      // the doors swing open: light falls in
        Path2D.Double beam = new Path2D.Double();
        beam.moveTo(x + 2, y + 2 * T - 6);
        beam.lineTo(x + w - 2, y + 2 * T - 6);
        beam.lineTo(x + w + 40, y + 5 * T);
        beam.lineTo(x - 40, y + 5 * T);
        beam.closePath();
        g.setColor(new Color(255, 235, 170, (int) (46 + 20 * pulse)));
        g.fill(beam);
    }

    /** Bobbing arrow towards the exit once it is open (draw after the lighting so it is always visible). */
    public void drawPointer(Graphics2D g, double camX, double camY, double zoom, int sw, int sh, double clk) {
        double hx, hy;
        if (exitOpen) { hx = (EXIT_ZONE.x + EXIT_ZONE.width / 2.0) * T; hy = (EXIT_ZONE.y + 1.2) * T; }
        else if (lapActive) {                                          // point at the nearest corner still to be reached
            int bi = -1;
            double bd = Double.MAX_VALUE;
            double mx = camX + sw / (2.0 * zoom), my = camY + sh / (2.0 * zoom);
            for (int i = 0; i < 4; i++) {
                if (lapHit[i]) continue;
                double d = Math.hypot(LAP_AT[i][0] * T - mx, LAP_AT[i][1] * T - my);
                if (d < bd) { bd = d; bi = i; }
            }
            if (bi < 0) return;
            hx = LAP_AT[bi][0] * T;
            hy = LAP_AT[bi][1] * T - 30;
        } else return;
        double sx = (hx - camX) * zoom, sy = (hy - camY) * zoom;
        Object aa = g.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        AffineTransform keep = g.getTransform();
        double bob = Math.sin(clk * 5) * 6;
        if (sx > 30 && sx < sw - 30 && sy > 90 && sy < sh - 30) {
            g.translate(sx, sy + 38 + bob);                          // an arrow pointing UP just below the doors
            fillArrowUp(g, 1.0);
        } else {
            double dx = sx - sw / 2.0, dy = sy - sh / 2.0;
            double k = Math.min((sw / 2.0 - 46) / Math.max(1e-6, Math.abs(dx)), (sh / 2.0 - 46) / Math.max(1e-6, Math.abs(dy)));
            g.translate(sw / 2.0 + dx * k, sh / 2.0 + dy * k);
            g.rotate(Math.atan2(dx, -dy));                           // the shape points up at angle 0
            g.translate(0, bob * 0.6);
            fillArrowUp(g, 0.75);
        }
        g.setTransform(keep);
        if (aa != null) g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, aa);
    }

    private static void fillArrowUp(Graphics2D g, double sc) {
        Path2D.Double p = new Path2D.Double();
        p.moveTo(0, 0);
        p.lineTo(22 * sc, 24 * sc);
        p.lineTo(9 * sc, 24 * sc);
        p.lineTo(9 * sc, 52 * sc);
        p.lineTo(-9 * sc, 52 * sc);
        p.lineTo(-9 * sc, 24 * sc);
        p.lineTo(-22 * sc, 24 * sc);
        p.closePath();
        g.setColor(new Color(0, 0, 0, 170));
        g.translate(3 * sc, 3 * sc);
        g.fill(p);
        g.translate(-3 * sc, -3 * sc);
        g.setColor(new Color(255, 225, 120));
        g.fill(p);
        g.setColor(new Color(150, 100, 20));
        g.setStroke(new BasicStroke((float) (2 * sc)));
        g.draw(p);
    }

    // ------------------------------------------------------------------ screen overlay (pages, notebook, keypad)
    public void drawOverlay(Graphics2D g, int w, int h) {
        Object aa = g.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        if (mode == Mode.NONE) {
            if (lapActive && !exitOpen) {                           // lap counter while the monster hunts you
                g.setFont(GameFonts.ui(20));
                String ls = "RUN!  Lap " + lapCount() + "/4 - reach every corner of the library";
                int lw = g.getFontMetrics().stringWidth(ls);
                g.setColor(new Color(0, 0, 0, 150));
                g.fillRoundRect(w / 2 - lw / 2 - 14, 52, lw + 28, 32, 12, 12);
                g.setColor(new Color(235, 80, 65));
                g.drawString(ls, w / 2 - lw / 2, 75);
            }
            if (anythingFound()) {                                  // small reminder of the notebook
                g.setFont(GameFonts.ui(14));
                String s = "Books " + booksFound() + "/4    [B] Notebook";
                int tw = g.getFontMetrics().stringWidth(s);
                g.setColor(new Color(0, 0, 0, 120));
                g.fillRoundRect(w - tw - 34, h - 36, tw + 20, 24, 10, 10);
                g.setColor(new Color(225, 205, 160));
                g.drawString(s, w - tw - 24, h - 19);
            }
        } else {
            g.setColor(new Color(0, 0, 0, 175));
            g.fillRect(0, 0, w, h);
            if (mode == Mode.PAGE) drawPage(g, w, h);
            else if (mode == Mode.NOTEBOOK) drawNotebook(g, w, h);
            else drawKeypad(g, w, h);
        }
        if (aa != null) g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, aa);
    }

    private static void paper(Graphics2D g, int x, int y, int w, int h, Color edge) {
        g.setColor(new Color(0, 0, 0, 120));
        g.fillRoundRect(x + 6, y + 8, w, h, 18, 18);
        g.setColor(new Color(224, 205, 165));
        g.fillRoundRect(x, y, w, h, 18, 18);
        g.setColor(new Color(204, 182, 140));
        g.fillRoundRect(x + 10, y + 10, w - 20, h - 20, 12, 12);
        g.setColor(new Color(236, 220, 184));
        g.fillRoundRect(x + 12, y + 12, w - 24, h - 24, 10, 10);
        g.setColor(edge);
        g.setStroke(new BasicStroke(3f));
        g.drawRoundRect(x, y, w, h, 18, 18);
    }

    private void drawPage(Graphics2D g, int w, int h) {
        boolean diary = pageBook == 4;
        int pw = 700, ph = 400, x = (w - pw) / 2, y = (h - ph) / 2;
        Color accent = diary ? new Color(130, 80, 45) : BOOK_COLOR[pageBook];
        paper(g, x, y, pw, ph, accent);
        BufferedImage img = diary ? diaryImg : bookImg[pageBook];
        if (img != null) {
            int ih = 150, iw = Math.max(1, img.getWidth() * ih / img.getHeight());
            g.drawImage(img, x + 40 + (140 - iw) / 2, y + 44, iw, ih, null);
        }
        g.setFont(GameFonts.ui(17));
        g.setColor(accent.darker());
        String title = diary ? "My Diary" : BOOK_TITLE[pageBook];
        drawCentered(g, title, x + 110, y + 230, 170);
        int tx = x + 215, ty = y + 56, tw = pw - 215 - 40;
        g.setFont(GameFonts.ui(16));
        g.setColor(new Color(60, 40, 25));
        FontMetrics fm = g.getFontMetrics();

        // [LESSON: DSA | Array]
        // lines stores indexed String data in a fixed-length array.
        String[] lines = diary ? DIARY_TEXT : BOOK_TEXT[pageBook];
        for (String para : lines)
            for (String ln : wrap(para, fm, tw)) {
                if (ln.isEmpty()) { ty += 10; continue; }                  // gap between paragraphs
                g.drawString(ln, tx, ty);
                ty += 21;
            }
        if (!diary) drawBeads(g, x + 215 + tw / 2, y + ph - 108, bitsFor(code[pageBook]), 1.0, true);
        g.setFont(GameFonts.ui(13));
        g.setColor(new Color(90, 65, 45));
        drawCentered(g, diary ? "[E] close    (the diary is in your notebook now: B)" : "Pencilled in the margin.    [E] close    [B] notebook later", x + pw / 2, y + ph - 22, pw);
    }

    private void drawNotebook(Graphics2D g, int w, int h) {
        int pw = 760, ph = 470, x = (w - pw) / 2, y = (h - ph) / 2;
        paper(g, x, y, pw, ph, new Color(110, 75, 45));
        g.setFont(GameFonts.ui(22));
        g.setColor(new Color(80, 50, 30));
        drawCentered(g, "NOTEBOOK", x + pw / 2, y + 44, pw);
        g.setFont(GameFonts.ui(14));
        g.setColor(new Color(90, 65, 45));
        drawCentered(g, diaryFound ? "Beads: 8  4  2  1  (lit = 1, dark = 0).  Order: school, science, world, roots." : "I know there is a key to reading these beads. Maybe a diary...", x + pw / 2, y + 68, pw);
        for (int i = 0; i < 4; i++) {
            int cx = x + 40 + i * 170, cy = y + 92;
            g.setColor(new Color(0, 0, 0, 25));
            g.fillRoundRect(cx, cy, 160, 230, 12, 12);
            g.setColor(BOOK_COLOR[i]);
            g.setStroke(new BasicStroke(2f));
            g.drawRoundRect(cx, cy, 160, 230, 12, 12);
            g.setFont(GameFonts.ui(15));
            g.setColor(new Color(70, 45, 30));
            drawCentered(g, (i + 1) + ".  " + (bookFound[i] ? BOOK_SHORT[i] : "???"), cx + 80, cy + 24, 156);
            BufferedImage img = bookImg[i];
            if (img != null) {
                Graphics2D g2 = (Graphics2D) g.create();
                if (!bookFound[i]) g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.18f));
                g2.drawImage(img, cx + 35, cy + 36, 90, 90, null);
                g2.dispose();
            }
            if (bookFound[i]) drawBeads(g, cx + 80, cy + 175, bitsFor(code[i]), 0.62, true);
            else { g.setFont(GameFonts.ui(14)); g.setColor(new Color(120, 95, 70)); drawCentered(g, "not found yet", cx + 80, cy + 180, 150); }
        }
        g.setFont(GameFonts.ui(14));
        g.setColor(new Color(90, 65, 45));
        drawCentered(g, "Books " + booksFound() + "/4" + (diaryFound ? "   -   Diary found" : "   -   Diary not found yet") + "      [B] close", x + pw / 2, y + ph - 26, pw);
        if (diaryFound) {
            g.setFont(GameFonts.ui(14));
            g.setColor(new Color(70, 45, 30));
            drawCentered(g, "\"I locked my tape in the vault. Four numbers.\"", x + pw / 2, y + ph - 52, pw);
        }
    }

    private void drawKeypad(Graphics2D g, int w, int h) {
        int pw = 520, ph = 330;
        int x = (w - pw) / 2 + (shake > 0 ? (int) (Math.sin(shake * 70) * 9) : 0), y = (h - ph) / 2;
        boolean opening = mode == Mode.OPENING;
        g.setColor(new Color(0, 0, 0, 130));
        g.fillRoundRect(x + 8, y + 10, pw, ph, 22, 22);
        GradientPaintHelper.fill(g, x, y, pw, ph);
        g.setColor(new Color(20, 22, 26));
        g.setStroke(new BasicStroke(4f));
        g.drawRoundRect(x, y, pw, ph, 22, 22);
        g.setFont(GameFonts.ui(26));
        g.setColor(new Color(225, 215, 190));
        drawCentered(g, "V A U L T", x + pw / 2, y + 48, pw);
        for (int i = 0; i < 4; i++) {
            int bx = x + 70 + i * 96, by = y + 80;
            g.setColor(new Color(10, 14, 12));
            g.fillRoundRect(bx, by, 80, 100, 10, 10);
            g.setColor(shake > 0 ? new Color(200, 50, 40) : (opening ? new Color(110, 220, 130) : new Color(90, 100, 105)));
            g.setStroke(new BasicStroke(3f));
            g.drawRoundRect(bx, by, 80, 100, 10, 10);
            g.setFont(GameFonts.ui(62));
            if (i < entry.length() || opening) {
                String d = opening ? "" + code[i] : "" + entry.charAt(i);
                g.setColor(opening ? new Color(120, 255, 150) : new Color(255, 200, 90));
                drawCentered(g, d, bx + 40, by + 72, 80);
            } else if ((int) (clock * 2) % 2 == 0 && i == entry.length()) {
                g.setColor(new Color(255, 200, 90, 160));
                g.fillRect(bx + 22, by + 78, 36, 5);
            }
        }
        g.setFont(GameFonts.ui(16));
        g.setColor(opening ? new Color(120, 255, 150) : new Color(235, 90, 70));
        drawCentered(g, opening ? "UNLOCKED" : keypadMsg, x + pw / 2, y + 212, pw);
        g.setFont(GameFonts.ui(14));
        g.setColor(new Color(170, 175, 170));
        drawCentered(g, "Type the 4 digits    ENTER = confirm    BACKSPACE = erase    ESC = leave", x + pw / 2, y + 262, pw);
        g.setFont(GameFonts.ui(14));
        g.setColor(new Color(150, 150, 140));
        drawCentered(g, "A wrong code makes noise.", x + pw / 2, y + 292, pw);
    }

    /** Four beads: lit (glowing gold) = 1, dark = 0, with the digit and its weight underneath. */
    private static void drawBeads(Graphics2D g, int cx, int cy, String bits, double sc, boolean labels) {
        int d = (int) (44 * sc), gap = (int) (16 * sc), total = 4 * d + 3 * gap, x0 = cx - total / 2;

        // [LESSON: DSA | Array]
        // weights stores indexed int data in a fixed-length array.
        int[] weights = {8, 4, 2, 1};
        g.setColor(new Color(110, 85, 60));
        g.setStroke(new BasicStroke((float) (3 * sc)));
        g.drawLine(x0 - 12, cy, x0 + total + 12, cy);                     // the string the beads sit on
        for (int i = 0; i < 4; i++) {
            int bx = x0 + i * (d + gap);
            boolean on = bits.charAt(i) == '1';
            if (on) {
                for (int k = 3; k >= 1; k--) {
                    g.setColor(new Color(255, 200, 70, 22 * (4 - k)));
                    g.fillOval(bx - 4 * k, cy - d / 2 - 4 * k, d + 8 * k, d + 8 * k);
                }
                g.setColor(new Color(255, 205, 80));
                g.fillOval(bx, cy - d / 2, d, d);
                g.setColor(new Color(255, 245, 190));
                g.fillOval(bx + d / 5, cy - d / 2 + d / 7, d / 3, d / 3);
                g.setColor(new Color(150, 100, 20));
            } else {
                g.setColor(new Color(40, 32, 28));
                g.fillOval(bx, cy - d / 2, d, d);
                g.setColor(new Color(95, 80, 68));
                g.fillOval(bx + d / 5, cy - d / 2 + d / 7, d / 4, d / 4);
                g.setColor(new Color(25, 20, 18));
            }
            g.setStroke(new BasicStroke((float) (2 * sc)));
            g.drawOval(bx, cy - d / 2, d, d);
            if (labels) {
                g.setFont(GameFonts.ui((int) (15 * sc)));
                g.setColor(new Color(70, 50, 35));
                drawCentered(g, "" + weights[i], bx + d / 2, cy + d / 2 + (int) (18 * sc), d);
            }
        }
    }

    private static void drawCentered(Graphics2D g, String s, int cx, int baseline, int maxW) {
        FontMetrics fm = g.getFontMetrics();
        g.drawString(s, cx - fm.stringWidth(s) / 2, baseline);
    }

    private static List<String> wrap(String text, FontMetrics fm, int maxW) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (String word : text.split(" ")) {
            if (cur.length() > 0 && fm.stringWidth(cur + " " + word) > maxW) { out.add(cur.toString()); cur.setLength(0); }
            if (cur.length() > 0) cur.append(' ');
            cur.append(word);
        }
        if (cur.length() > 0) out.add(cur.toString());
        out.add("");                                                       // a blank line between paragraphs
        return out;
    }

    /** A tiny helper so the keypad has a brushed-metal panel without extra imports in the main body. */
    private static final class GradientPaintHelper {
        static void fill(Graphics2D g, int x, int y, int w, int h) {
            g.setPaint(new java.awt.GradientPaint(x, y, new Color(88, 92, 98), x, y + h, new Color(44, 47, 52)));
            g.fillRoundRect(x, y, w, h, 22, 22);
            g.setPaint(null);
        }
    }

    // ------------------------------------------------------------------ sprites
    private static BufferedImage sprite(String name) {
        for (String res : new String[] {"/assets/sprites/" + name + ".png", "/sprites/" + name + ".png"}) {
            try (InputStream in = LibraryPuzzle.class.getResourceAsStream(res)) {
                if (in != null) return ImageIO.read(in);
            } catch (Exception e) { /* next */ }
        }
        for (String path : new String[] {"src/assets/sprites/" + name + ".png", "assets/sprites/" + name + ".png", "res/sprites/" + name + ".png"}) {
            try {
                File f = new File(path);
                if (f.exists()) return ImageIO.read(f);
            } catch (Exception e) { /* next */ }
        }
        System.err.println("[LibraryPuzzle] sprite not found: " + name + ".png (put it in src/assets/sprites/)");
        return null;
    }
}
