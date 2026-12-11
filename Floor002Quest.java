package filecode;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.KeyEvent;
import java.awt.geom.AffineTransform;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Everything special about the 2nd floor ("the fear of falling"):
 *
 *   - 6 chasms across the floor (A..E + the FINAL one). Each is a wall-to-wall pit that this class turns solid when the
 *     floor loads (Floor002.tmj needs no change), so there is NO way round it: the only way across is the one-tile
 *     bridge lane through the pit, and every lane costs planks. The chasms sit on the doorways of the ONE route from
 *     the stairs to the exit hall, so laying planks is required to finish the floor. A further 22 broken patches
 *     (DECOR) are solid scenery that is never needed.
 *   - 12 loose planks lie around the floor (fixed places, spread over the zones the player reaches one after another).
 *     Stand next to one and press E. Gaps A..E each take their own number of planks (all at once when you press E).
 *   - The bridges are one tile wide: while you stand on one you are forced to crouch (no sprinting).
 *   - A tape recorder in the room before the final hall. Playing it (E) shows the child's recording as subtitles.
 *   - The FINAL gap can never be bridged completely: at most FINAL_MAX_PLANKS planks fit, one tile stays open. After
 *     the tape has been heard, E starts the leap-of-faith key minigame (W A S D or the arrow keys). Success carries the
 *     player over, sets the "leap_done" flag and unlocks the exit down to the basement (Floor003).
 *
 * Quest flags reported to SystemQuest through Hooks.flag(): "bridges_done", "tape_heard", "leap_done".
 * Sprites: assets/sprites/plank_1..5.png (missing files fall back to plain brown boards).
 */
public final class Floor002Quest {

    /** What this class needs from GamePanel. */
    // [LESSON: OOP 4 | Abstraction]
    // Defines a contract that implementing objects must fulfill.
    public interface Hooks {
        void toast(String text);
        void say(String... lines);
        boolean dialogueActive();
        void noise(double x, double y, double radius);
        void flag(String name);
    }

    // ------------------------------------------------------------------ configuration (all in TILES) ------------
    // [LESSON: OOP 1 | Encapsulation]
    // Private state; related fields are managed within this class.
    private static final int T = GameMap.TILE;

    /** Gap definition: lane start tile, lane direction, lane length, planks needed (final: planks that fit at most). */
    private static final class Gap {
        final String id;
        final Rectangle pit;      // the chasm, in tiles (col, row, width, height): wall to wall across the passage
        final int startC, startR, dc, dr, length, need;
        final boolean last;
        int laid;                 // lane tiles bridged so far
        boolean built;            // regular gaps: fully bridged
        boolean leaped;           // final gap: crossed by the leap
        Gap(String id, Rectangle pit, int startC, int startR, int dc, int dr, int length, int need, boolean last) {
            this.id = id;
            this.pit = pit;
            this.startC = startC;
            this.startR = startR;
            this.dc = dc;
            this.dr = dr;
            this.length = length;
            this.need = need;
            this.last = last;
        }
    }

    // The chasms. pit = (col, row, width, height) in tiles; it must span the passage wall to wall so nobody can walk round it.
    // lane = start tile + direction + length: the one-tile bridge through the pit (it must lie inside the pit).
    // need = planks the lane costs (edit the costs here). Together they are the ONLY route to the exit hall:
    //   spawn -> A -> B -> C -> D -> E -> tape -> F (leap) -> exit hatch
    // [LESSON: DSA | Array]
    // GAPS stores indexed Gap data in a fixed-length array.
    private static final Gap[] GAPS = {
        new Gap("A", new Rectangle(20, 13, 14,  2), 26, 14,  0, -1, 2, 1, false),   // collapsed entrance of the north room (door_04)
        new Gap("B", new Rectangle(16,  3,  3, 12), 18,  8, -1,  0, 3, 2, false),   // long crack behind door_02, into the west room
        new Gap("C", new Rectangle( 1, 16, 14,  3),  7, 16,  0,  1, 3, 2, false),   // bedroom below door_03
        new Gap("D", new Rectangle( 9, 32,  6,  3), 11, 32,  0,  1, 3, 2, false),   // corridor below door_12
        new Gap("E", new Rectangle( 1, 42, 14,  4), 11, 42,  0,  1, 4, 2, false),   // the hall below door_14
        new Gap("F", new Rectangle(11, 58,  5, 13), 11, 59,  1,  0, 5, 3, true)     // the FINAL chasm: needs 3 planks, only FINAL_MAX_PLANKS can ever be laid
    };

    /** Decorative broken floor (col, row, width, height): solid, never needed, never crossable. */
    // [LESSON: DSA | 2D array]
    // DECOR stores indexed int data in nested arrays.
    private static final int[][] DECOR = {
        {56, 6, 3, 3},
        {22, 8, 3, 2},
        {7, 10, 3, 2},
        {41, 10, 2, 3},
        {18, 17, 2, 2},
        {35, 17, 2, 2},
        {52, 17, 2, 2},
        {68, 19, 2, 2},
        {4, 23, 3, 2},
        {44, 24, 2, 2},
        {24, 29, 2, 3},
        {38, 30, 4, 3},
        {59, 35, 2, 3},
        {22, 40, 3, 3},
        {3, 47, 2, 3},
        {26, 49, 3, 2},
        {65, 53, 3, 2},
        {20, 54, 3, 2},
        {8, 60, 2, 3},
        {57, 60, 2, 2},
        {43, 63, 2, 2},
        {25, 65, 2, 3}
    };
    private static final int FINAL_MAX_PLANKS = 2;
    private static final int LAND_COL = 16, LAND_ROW = 59;           // where the leap lands (beyond the last lane tile)
    private static final Rectangle EXIT_ZONE = new Rectangle(19, 58, 3, 2);   // keep in sync with Floor002.java
    private static final int TAPE_COL = 13, TAPE_ROW = 52;

    /** 12 planks: 6 in the first zone, then 1, 2, 1, 1, 1 in the zones that open up after gaps A..E. (col,row) */
    // [LESSON: DSA | 2D array]
    // PLANKS stores indexed int data in nested arrays.
    private static final int[][] PLANKS = {
        {54, 63}, {44, 49}, {33, 32}, {48, 39}, {64, 32}, {26, 54},
        {31, 6},
        {6, 6}, {3, 13},
        {6, 28},
        {4, 38},
        {2, 67}
    };

    // [LESSON: DSA | Array]
    // TAPE_LINES stores indexed String data in a fixed-length array.
    private static final String[] TAPE_LINES = {
        "(Tape)  Don't fall. Don't make a mistake.",
        "They always said I could do better. That I just needed to try harder.",
        "Every step had to be right. Every answer had to be right.",
        "I kept trying to be the child they wanted me to be.",
        "But what if I wasn't enough?",
        "What if I fell?",
        "I don't think they were afraid of me falling.",
        "I think I was afraid of disappointing them."
    };

    // minigame: configurable keys (WASD and the arrow keys both work), length and time per key
    // [LESSON: DSA | 2D array]
    // KEY_CODES stores indexed int data in nested arrays.
    private static final int[][] KEY_CODES = {{KeyEvent.VK_W, KeyEvent.VK_UP}, {KeyEvent.VK_A, KeyEvent.VK_LEFT},
                                              {KeyEvent.VK_S, KeyEvent.VK_DOWN}, {KeyEvent.VK_D, KeyEvent.VK_RIGHT}};

    // [LESSON: DSA | Array]
    // KEY_LABELS stores indexed String data in a fixed-length array.
    private static final String[] KEY_LABELS = {"W", "A", "S", "D"};
    private static final int SEQUENCE_LENGTH = 6;
    private static final double FIRST_KEY_TIME = 2.6, KEY_TIME_STEP = 0.15, LEAP_SECONDS = 0.9;

    // ------------------------------------------------------------------ state ------------------------------------
    private static final int REACH_PICKUP = 40, REACH_TAPE = 70, REACH_GAP = 90;

    private final Hooks hooks;
    private final int cols, rows;

    // [LESSON: DSA | 2D array]
    // bridgeTile stores indexed boolean data in nested arrays.
    private final boolean[][] bridgeTile;

    // [LESSON: DSA | 2D array]
    // chasm stores indexed boolean data in nested arrays.
    private final boolean[][] chasm;                         // every pit tile (gaps + decoration), including the lane tiles
    private final CollisionMap floorCol;

    // [LESSON: DSA | Array]
    // taken stores indexed boolean data in a fixed-length array.
    private final boolean[] taken = new boolean[PLANKS.length];

    // [LESSON: DSA | ArrayList]
    // Resizable, ordered list.
    private final List<Piece> pieces = new ArrayList<>();
    private final Random rng = new Random();
    private int carried;
    private boolean tapePlaying, tapeHeard, leapDone, bridgesDone, bridgeHinted;
    private int near = -1;                                   // loose plank in reach, -1 = none
    private KeyHandler keys;
    private CollisionMap lastCol;

    private enum Phase { OFF, PLAY, FAIL, LEAP }
    private Phase phase = Phase.OFF;

    // [LESSON: DSA | Array]
    // seq stores indexed int data in a fixed-length array.
    private int[] seq = new int[SEQUENCE_LENGTH];
    private int idx;
    private double timeLeft, failT, leapT, flash;
    private String failText = "";
    private double startX, startY, endX, endY;
    private int attempts;

    private static final class Piece {
        final Rectangle area;
        final boolean horizontal;
        final int v1, v2;
        Piece(Rectangle area, boolean horizontal, int v1, int v2) {
            this.area = area;
            this.horizontal = horizontal;
            this.v1 = v1;
            this.v2 = v2;
        }
    }

    public Floor002Quest(GameMap gm, Hooks hooks) {
        this.hooks = hooks;
        this.cols = gm.getCollision().getCols();
        this.rows = gm.getCollision().getRows();
        this.bridgeTile = new boolean[rows][cols];
        this.chasm = new boolean[rows][cols];
        this.floorCol = gm.getCollision();
        for (Gap g : GAPS) breakFloor(g.pit.x, g.pit.y, g.pit.width, g.pit.height);
        for (int[] d : DECOR) breakFloor(d[0], d[1], d[2], d[3]);
    }

    /** Collapses the floor tiles of a rectangle: they turn solid (walls and doors in it are left as they are). */
    private void breakFloor(int c0, int r0, int w, int h) {
        for (int r = r0; r < r0 + h; r++)
            for (int c = c0; c < c0 + w; c++) {
                if (c < 0 || r < 0 || c >= cols || r >= rows || floorCol.isSolidTile(c, r)) continue;
                chasm[r][c] = true;
                floorCol.setSolid(c, r, true);
            }
    }

    // ------------------------------------------------------------------ queries ----------------------------------
    public int getCarried() {
        return carried;
    }
    public boolean isLeapDone() {
        return leapDone;
    }
    public boolean isTapeHeard() {
        return tapeHeard;
    }
    public boolean isMinigameActive() {
        return phase != Phase.OFF;
    }

    /** Regular chasms (A..E) bridged so far / in total. */
    public int gapsBuilt() {
        int n = 0;
        for (Gap g : GAPS) if (!g.last && g.built) n++;
        return n;
    }
    public int gapsTotal() {
        int n = 0;
        for (Gap g : GAPS) if (!g.last) n++;
        return n;
    }

    /** Short progress text for the HUD under the goal. */
    public String statusLine() {
        return "Planks " + carried + "   Bridges " + gapsBuilt() + "/" + gapsTotal() + (leapDone ? "   Hatch open" : "");
    }

    /** True while the player stands on one of the narrow plank bridges (GamePanel forces a crouch there). */
    public boolean onBridge(Player p) {
        Rectangle2D hb = p.getHitbox();
        int c = (int) Math.floor(hb.getCenterX() / T), r = (int) Math.floor(hb.getCenterY() / T);
        return c >= 0 && r >= 0 && c < cols && r < rows && bridgeTile[r][c];
    }

    // ------------------------------------------------------------------ per frame --------------------------------
    public void update(double dt, Player p, CollisionMap col, KeyHandler keys) {
        this.keys = keys;
        this.lastCol = col;
        if (tapePlaying && !hooks.dialogueActive()) {
            tapePlaying = false;
            if (!tapeHeard) { tapeHeard = true; hooks.flag("tape_heard"); }
        }
        if (onBridge(p) && !bridgeHinted) {
            bridgeHinted = true;
            hooks.toast("The boards are narrow. You keep low to stay balanced.");
        }
        if (phase != Phase.OFF) { updateMinigame(dt, p); return; }

        near = -1;
        double best = Double.MAX_VALUE;
        Rectangle2D hb = p.getHitbox();
        for (int i = 0; i < PLANKS.length; i++) {
            if (taken[i]) continue;
            double cx = (PLANKS[i][0] + 0.5) * T, cy = (PLANKS[i][1] + 0.5) * T;
            double d = Math.hypot(cx - hb.getCenterX(), cy - hb.getCenterY());
            if (d < T / 2.0 + REACH_PICKUP && d < best) { best = d; near = i; }
        }
    }

    private boolean tapeInReach(Player p) {
        Rectangle2D hb = p.getHitbox();
        return Math.hypot((TAPE_COL + 0.5) * T - hb.getCenterX(), (TAPE_ROW + 0.5) * T - hb.getCenterY()) < REACH_TAPE;
    }

    /** The gap the player is standing at (the end of the bridge built so far counts as its edge), or null. */
    private Gap gapInReach(Player p) {
        Rectangle2D hb = p.getHitbox();
        double px = hb.getCenterX(), py = hb.getCenterY(), bd = REACH_GAP;
        Gap best = null;
        for (Gap g : GAPS) {
            if (g.last ? g.leaped : g.built) continue;
            int i = Math.min(g.laid, g.length - 1);
            double ax = (g.startC + g.dc * i + 0.5) * T, ay = (g.startR + g.dr * i + 0.5) * T;
            double d = Math.hypot(px - ax, py - ay);
            if (d < bd) { bd = d; best = g; }
        }
        return best;
    }

    public String prompt(Player p) {
        if (phase != Phase.OFF) return null;
        if (near >= 0) return "Pick up plank";
        if (tapeInReach(p)) return tapePlaying ? null : (tapeHeard ? "Play the tape again" : "Play the tape recording");
        Gap g = gapInReach(p);
        if (g == null) return null;
        if (!g.last) return carried >= g.need ? "Lay " + g.need + (g.need == 1 ? " plank" : " planks") + " across the gap"
                                              : "Broken floor (needs " + g.need + " planks, you have " + carried + ")";
        if (!tapeHeard) return "The floor ends here";
        return carried > 0 && g.laid == 0 ? "Lay your planks across the gap" : "Take the leap of faith";
    }

    public boolean hasTarget(Player p) {
        return phase != Phase.OFF || prompt(p) != null;
    }

    /** E pressed. Returns true if something here handled it. */
    public boolean interact(Player p, CollisionMap col) {
        if (phase != Phase.OFF) return true;
        if (near >= 0) {
            taken[near] = true;
            carried++;
            near = -1;
            hooks.toast("Picked up a wooden plank (" + carried + ").");
            return true;
        }
        if (tapeInReach(p)) {
            if (tapePlaying) { hooks.toast("The tape is still playing."); return true; }
            tapePlaying = true;
            hooks.say(TAPE_LINES);
            return true;
        }
        Gap g = gapInReach(p);
        if (g == null) return false;
        if (!g.last) {
            if (carried < g.need) { hooks.toast("Not enough planks. This gap needs " + g.need + " (you have " + carried + ")."); return true; }
            carried -= g.need;
            lay(g, g.length, col);
            g.built = true;
            hooks.noise(p.getX(), p.getY(), 4.5 * T);                  // hammering boards is loud
            hooks.toast("You lay " + g.need + (g.need == 1 ? " plank" : " planks") + " across the gap.");
            boolean all = true;
            for (Gap o : GAPS) if (!o.last && !o.built) all = false;
            if (all && !bridgesDone) { bridgesDone = true; hooks.flag("bridges_done"); }
            return true;
        }
        // ---- the final gap
        if (!tapeHeard) {
            hooks.say("My legs won't move. I can't do this yet.", "There is something I should understand first. Maybe behind me.");
            return true;
        }
        if (g.laid == 0 && carried > 0) {
            int use = Math.min(carried, FINAL_MAX_PLANKS);                // can never be bridged completely
            carried -= use;
            lay(g, Math.min(g.length - 1, use * 2), col);
            hooks.noise(p.getX(), p.getY(), 4.5 * T);
            hooks.toast("The planks stop short. One board is missing.");
            return true;
        }
        startMinigame();
        return true;
    }

    /** Bridges `tiles` lane tiles of the gap (from its start) and makes them walkable. */
    private void lay(Gap g, int tiles, CollisionMap col) {
        int from = g.laid;
        int to = Math.max(from, Math.min(g.length, tiles));
        for (int i = from; i < to; i++) {
            int c = g.startC + g.dc * i, r = g.startR + g.dr * i;
            col.setSolid(c, r, false);
            bridgeTile[r][c] = true;
        }
        g.laid = to;
        // visuals: boards of 2 tiles each
        for (int i = from; i < to; i += 2) {
            int j = Math.min(to - 1, i + 1);
            int c0 = g.startC + g.dc * i, r0 = g.startR + g.dr * i, c1 = g.startC + g.dc * j, r1 = g.startR + g.dr * j;
            Rectangle area = new Rectangle(Math.min(c0, c1) * T, Math.min(r0, r1) * T, (Math.abs(c1 - c0) + 1) * T, (Math.abs(r1 - r0) + 1) * T);
            pieces.add(new Piece(area, g.dc != 0, rng.nextInt(5), rng.nextInt(5)));
        }
    }

    // ------------------------------------------------------------------ leap-of-faith minigame ------------------
    private double timeFor(int i) {
        return Math.max(1.1, FIRST_KEY_TIME - KEY_TIME_STEP * i);
    }

    private void startMinigame() {
        attempts = 0;
        newSequence();
        hooks.toast("Press the keys as they appear. Don't look down.");
    }

    private void newSequence() {
        phase = Phase.PLAY;
        idx = 0;
        int prev = -1;
        for (int i = 0; i < seq.length; i++) {
            int k;
            do { k = rng.nextInt(KEY_CODES.length); } while (k == prev);
            seq[i] = k;
            prev = k;
        }
        timeLeft = timeFor(0);
        if (keys != null) keys.clearPressed();
    }

    private int readDirection() {
        int found = -1;
        for (int k = 0; k < KEY_CODES.length; k++)
            for (int code : KEY_CODES[k])
                if (keys.consume(code) && found < 0) found = k;       // consume every key so none is left over
        return found;
    }

    private void fail(String text) {
        phase = Phase.FAIL;
        failT = 1.2;
        failText = text;
        attempts++;
        flash = 0.25;
    }

    private void updateMinigame(double dt, Player p) {
        if (flash > 0) flash -= dt;
        switch (phase) {
            case PLAY: {
                if (keys.consume(KeyEvent.VK_X)) {                    // step back: always a safe way out
                    phase = Phase.OFF;
                    hooks.toast("You step back from the edge.");
                    return;
                }
                timeLeft -= dt;
                int pressed = readDirection();
                if (pressed >= 0) {
                    if (pressed == seq[idx]) {
                        idx++;
                        flash = 0.12;
                        if (idx >= seq.length) beginLeap(p); else timeLeft = timeFor(idx);
                    } else fail("Wrong way. Your body froze.");
                } else if (timeLeft <= 0) fail("You hesitated.");
                break;
            }
            case FAIL:
                failT -= dt;
                if (failT <= 0) newSequence();
                break;
            case LEAP: {
                leapT += dt / LEAP_SECONDS;
                double t = Math.min(1, leapT), e = t * t * (3 - 2 * t);
                p.setPosition(startX + (endX - startX) * e, startY + (endY - startY) * e - Math.sin(Math.PI * t) * 26);
                if (t >= 1) {
                    p.setPosition(endX, endY);
                    phase = Phase.OFF;
                    for (Gap g : GAPS) if (g.last) g.leaped = true;
                    leapDone = true;
                    hooks.flag("leap_done");
                    hooks.toast("The way down is open.");
                }
                break;
            }
            default: break;
        }
    }

    private void beginLeap(Player p) {
        phase = Phase.LEAP;
        leapT = 0;
        flash = 0.4;
        startX = p.getX();
        startY = p.getY();
        endX = LAND_COL * T + T / 2.0;
        endY = LAND_ROW * T + T - 6;
    }

    // ------------------------------------------------------------------ drawing ----------------------------------
    // [LESSON: DSA | Array]
    // horiz stores indexed BufferedImage data in a fixed-length array.
    private static BufferedImage[] horiz, vert;

    private static synchronized void loadSprites() {
        if (horiz != null) return;
        horiz = new BufferedImage[5];
        vert = new BufferedImage[5];
        for (int i = 0; i < 5; i++) {
            BufferedImage b = Cabinet.loadSprite("/assets/sprites/plank_" + (i + 1) + ".png");
            horiz[i] = b;
            vert[i] = b == null ? null : rotate90(b);
        }
    }

    private static BufferedImage rotate90(BufferedImage src) {
        BufferedImage out = new BufferedImage(src.getHeight(), src.getWidth(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        AffineTransform at = new AffineTransform();
        at.translate(src.getHeight(), 0);
        at.rotate(Math.PI / 2);
        g.drawImage(src, at, null);
        g.dispose();
        return out;
    }

    /** A plank picture for the HUD (null if the PNGs are missing). */
    public static BufferedImage icon() {
        loadSprites();
        return horiz[2];
    }

    /** World space (the caller already translated by the camera): bridges, loose planks, tape recorder, exit hatch. */
    public void drawWorld(Graphics2D g, double clock) {
        loadSprites();
        Object oldInterp = g.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        drawChasms(g);
        drawExit(g, clock);
        for (Piece pc : pieces) drawPiece(g, pc);
        for (int i = 0; i < PLANKS.length; i++) if (!taken[i]) drawLoosePlank(g, i, i == near, clock);
        drawTape(g, clock);
        if (oldInterp != null) g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, oldInterp);
    }

    private void drawPiece(Graphics2D g, Piece pc) {
        Rectangle a = pc.area;
        g.setColor(new Color(0, 0, 0, 110));
        g.fillRect(a.x, a.y, a.width, a.height);

        // [LESSON: DSA | Array]
        // set stores indexed BufferedImage data in a fixed-length array.
        BufferedImage[] set = pc.horizontal ? horiz : vert;
        if (pc.horizontal) {
            int ph = a.height / 2;
            board(g, set[pc.v1], a.x, a.y + 1, a.width, ph - 1);
            board(g, set[pc.v2], a.x, a.y + ph, a.width, ph - 1);
        } else {
            int pw = a.width / 2;
            board(g, set[pc.v1], a.x + 1, a.y, pw - 1, a.height);
            board(g, set[pc.v2], a.x + pw, a.y, pw - 1, a.height);
        }
    }

    private void board(Graphics2D g, BufferedImage img, int x, int y, int w, int h) {
        if (img != null) { g.drawImage(img, x, y, w, h, null); return; }
        g.setColor(new Color(92, 66, 42));
        g.fillRect(x, y, w, h);
        g.setColor(new Color(40, 28, 18));
        g.drawRect(x, y, w, h);
    }

    private void drawLoosePlank(Graphics2D g, int i, boolean highlighted, double clock) {
        double x = (PLANKS[i][0] + 0.5) * T + (i * 7 % 11) - 5, y = (PLANKS[i][1] + 0.5) * T + (i * 5 % 9) - 4;
        double angle = ((i * 37) % 70 - 35) / 100.0;
        g.setColor(new Color(0, 0, 0, 80));
        g.fillOval((int) x - 36, (int) y - 5, 72, 18);
        AffineTransform old = g.getTransform();
        g.rotate(angle, x, y);
        board(g, horiz[i % 5], (int) x - 38, (int) y - 10, 76, 20);
        if (highlighted) {
            float pulse = (float) (0.55 + 0.45 * Math.sin(clock * 5));
            g.setColor(new Color(255, 232, 140, (int) (170 * pulse)));
            g.drawRoundRect((int) x - 41, (int) y - 13, 82, 26, 8, 8);
        }
        g.setTransform(old);
    }

    private void drawTape(Graphics2D g, double clock) {
        int cx = (int) ((TAPE_COL + 0.5) * T), cy = (int) ((TAPE_ROW + 0.5) * T);
        boolean glowing = !tapeHeard || tapePlaying;
        if (glowing) {
            int a = (int) (45 + 30 * Math.sin(clock * 3));
            g.setColor(new Color(255, 80, 60, Math.max(0, a)));
            g.fillOval(cx - 26, cy - 26, 52, 52);
        }
        g.setColor(new Color(0, 0, 0, 90));
        g.fillOval(cx - 20, cy + 6, 40, 12);
        g.setColor(new Color(34, 32, 30));
        g.fillRoundRect(cx - 18, cy - 12, 36, 24, 6, 6);
        g.setColor(new Color(90, 86, 80));
        g.drawRoundRect(cx - 18, cy - 12, 36, 24, 6, 6);
        g.setColor(new Color(200, 196, 188));
        g.fillOval(cx - 13, cy - 6, 10, 10);
        g.fillOval(cx + 3, cy - 6, 10, 10);
        g.setColor(new Color(20, 18, 16));
        g.fillOval(cx - 10, cy - 3, 4, 4);
        g.fillOval(cx + 6, cy - 3, 4, 4);
        g.setColor(tapePlaying && ((int) (clock * 3) % 2 == 0) ? new Color(255, 60, 50) : new Color(120, 30, 26));
        g.fillOval(cx - 2, cy + 6, 5, 5);
    }

    /** True for a tile of real, open floor (not a pit, not a wall): the pit grows a broken rim where it meets one. */
    private boolean floorAt(int c, int r) {
        return c >= 0 && r >= 0 && c < cols && r < rows && !chasm[r][c] && !floorCol.isSolidTile(c, r);
    }

    /** The pits: near-black, with splintered boards along every edge that touches the floor. Bridges are drawn on top. */
    private void drawChasms(Graphics2D g) {
        java.awt.Rectangle clip = g.getClipBounds();
        int c0 = 0, r0 = 0, c1 = cols - 1, r1 = rows - 1;
        if (clip != null) {                                           // only what the camera can see
            c0 = Math.max(0, clip.x / T - 1);
            r0 = Math.max(0, clip.y / T - 1);
            c1 = Math.min(cols - 1, (clip.x + clip.width) / T + 1);
            r1 = Math.min(rows - 1, (clip.y + clip.height) / T + 1);
        }
        for (int r = r0; r <= r1; r++)
            for (int c = c0; c <= c1; c++) {
                if (!chasm[r][c]) continue;
                int x = c * T, y = r * T;
                g.setColor(new Color(6, 5, 5));
                g.fillRect(x, y, T, T);
                if (floorAt(c, r - 1)) rim(g, x, y, 1, 0, 0, 1, c, r, 0);                 // floor above: edge runs along the top
                if (floorAt(c, r + 1)) rim(g, x, y + T, 1, 0, 0, -1, c, r, 1);            // floor below
                if (floorAt(c - 1, r)) rim(g, x, y, 0, 1, 1, 0, c, r, 2);                 // floor to the left
                if (floorAt(c + 1, r)) rim(g, x + T, y, 0, 1, -1, 0, c, r, 3);            // floor to the right
            }
    }

    /**
     * One broken edge of a pit tile. (ox, oy) = start of the edge, (ux, uy) = direction along it, (nx, ny) = direction into the pit.
     * Draws a dark-wood band, a lighter splintered lip and a few jagged teeth reaching into the dark (fixed per tile).
     */
    private void rim(Graphics2D g, int ox, int oy, int ux, int uy, int nx, int ny, int c, int r, int side) {
        int h = (c * 7349 + r * 9151 + side * 31337) & 0x7fffffff;
        int band = 6 + h % 3;
        g.setColor(new Color(52, 36, 23));
        edgePoly(g, ox, oy, ux, uy, nx, ny, new int[][] {{0, 0}, {T, 0}, {T, band}, {0, band}});
        g.setColor(new Color(116, 84, 52));                                                   // the worn lip of the floor
        edgePoly(g, ox, oy, ux, uy, nx, ny, new int[][] {{0, 0}, {T, 0}, {T, 2}, {0, 2}});
        g.setColor(new Color(34, 24, 16));
        for (int i = 0; i < 5; i++) {                                                         // splinters
            int hh = (h >> (i * 3)) & 0x7fff;
            int t0 = i * 10 + hh % 5, len = 5 + (hh >> 3) % 9, wd = 4 + (hh >> 6) % 4;
            edgePoly(g, ox, oy, ux, uy, nx, ny, new int[][] {{t0, band - 1}, {t0 + wd, band - 1}, {t0 + wd / 2, band + len}});
        }
    }

    private static void edgePoly(Graphics2D g, int ox, int oy, int ux, int uy, int nx, int ny, int[][] td) {
        // [LESSON: DSA | Array]
        // xs stores indexed int data in a fixed-length array.
        int[] xs = new int[td.length], ys = new int[td.length];
        for (int i = 0; i < td.length; i++) {
            xs[i] = ox + ux * td[i][0] + nx * td[i][1];
            ys[i] = oy + uy * td[i][0] + ny * td[i][1];
        }
        g.fillPolygon(xs, ys, td.length);
    }

    private void drawExit(Graphics2D g, double clock) {
        int x = EXIT_ZONE.x * T, y = EXIT_ZONE.y * T, w = EXIT_ZONE.width * T, h = EXIT_ZONE.height * T;
        g.setColor(new Color(6, 5, 5));
        g.fillRect(x, y, w, h);
        g.setColor(new Color(110, 78, 46));
        g.setStroke(new BasicStroke(3f));
        g.drawRect(x + 1, y + 1, w - 2, h - 2);
        g.setStroke(new BasicStroke(1f));
        for (int i = 1; i <= 4; i++) {                                    // steps going down into the dark
            int a = 120 - i * 22;
            g.setColor(new Color(60, 44, 28, Math.max(20, a)));
            g.fillRect(x + 6 + i * 4, y + 6 + i * 8, w - 12 - i * 8, 4);
        }
        if (!leapDone) {                                                   // boarded up until the leap is done
            g.setColor(new Color(74, 52, 30));
            g.setStroke(new BasicStroke(9f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER));
            g.drawLine(x + 6, y + 8, x + w - 6, y + h - 8);
            g.drawLine(x + 6, y + h - 8, x + w - 6, y + 8);
            g.setStroke(new BasicStroke(1f));
        } else {
            int a = (int) (40 + 30 * Math.sin(clock * 2.4));
            g.setColor(new Color(255, 240, 200, Math.max(0, a)));
            g.fillRect(x, y, w, h);
        }
    }

    /** Screen space: the leap-of-faith overlay. Call it last. */
    public void drawMinigame(Graphics2D g, int w, int h, double clock) {
        if (phase == Phase.OFF) return;
        Object aa = g.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        float pulse = (float) (0.5 + 0.5 * Math.sin(clock * (phase == Phase.PLAY ? 7 : 3)));
        g.setColor(new Color(0, 0, 0, 120 + (int) (50 * pulse)));
        g.fillRect(0, 0, w, h);
        g.setColor(new Color(150, 0, 0, 25 + (int) (40 * pulse)));
        g.fillRect(0, 0, w, 40);
        g.fillRect(0, h - 40, w, 40);
        if (flash > 0) {
            g.setColor(phase == Phase.FAIL ? new Color(200, 0, 0, (int) Math.min(120, flash * 480))
                                           : new Color(255, 255, 255, (int) Math.min(110, flash * 330)));
            g.fillRect(0, 0, w, h);
        }
        Font big = GameFonts.ui(84), mid = GameFonts.ui(22), small = GameFonts.ui(13);
        g.setFont(mid);
        FontMetrics fm = g.getFontMetrics();
        String title = phase == Phase.LEAP ? "..." : phase == Phase.FAIL ? failText : "Don't look down.";
        g.setColor(new Color(235, 225, 205));
        g.drawString(title, (w - fm.stringWidth(title)) / 2, h / 2 - 130);

        if (phase == Phase.PLAY) {
            int size = 150, bx = (w - size) / 2, by = h / 2 - 90;
            int shake = (int) (Math.sin(clock * 55) * Math.max(0, (1 - timeLeft / timeFor(idx))) * 4);
            g.setColor(new Color(20, 18, 16, 230));
            g.fillRoundRect(bx + shake, by, size, size, 22, 22);
            g.setColor(new Color(225, 205, 160));
            g.setStroke(new BasicStroke(3f));
            g.drawRoundRect(bx + shake, by, size, size, 22, 22);
            g.setFont(big);
            FontMetrics bf = g.getFontMetrics();
            String k = KEY_LABELS[seq[idx]];
            g.drawString(k, bx + shake + (size - bf.stringWidth(k)) / 2, by + (size + bf.getAscent()) / 2 - 12);
            double frac = Math.max(0, Math.min(1, timeLeft / timeFor(idx)));       // time bar
            g.setColor(new Color(0, 0, 0, 200));
            g.fillRoundRect(bx, by + size + 14, size, 10, 6, 6);
            g.setColor(frac > 0.35 ? new Color(230, 200, 100) : new Color(220, 60, 50));
            g.fillRoundRect(bx, by + size + 14, (int) (size * frac), 10, 6, 6);
            int dots = seq.length, dx0 = w / 2 - dots * 16 + 8;                   // progress
            for (int i = 0; i < dots; i++) {
                g.setColor(i < idx ? new Color(240, 225, 170) : i == idx ? new Color(255, 255, 255) : new Color(90, 85, 78));
                g.fillOval(dx0 + i * 32, by + size + 40, 14, 14);
            }
            g.setFont(small);
            g.setColor(new Color(180, 170, 150));
            String hint = "W A S D or the arrow keys     X: step back     ESC: pause";
            g.drawString(hint, (w - g.getFontMetrics().stringWidth(hint)) / 2, h / 2 + 150);
            if (attempts > 0) {
                String at = "Attempt " + (attempts + 1);
                g.drawString(at, (w - g.getFontMetrics().stringWidth(at)) / 2, h / 2 + 170);
            }
        } else if (phase == Phase.FAIL) {
            g.setFont(small);
            g.setColor(new Color(200, 170, 150));
            String again = "Again...";
            g.drawString(again, (w - g.getFontMetrics().stringWidth(again)) / 2, h / 2);
        }
        if (aa != null) g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, aa);
    }
}
