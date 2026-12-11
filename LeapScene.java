package filecode;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.event.KeyEvent;
import filecode.Entity.Direction;
import java.awt.geom.RoundRectangle2D;
import java.util.List;
import java.util.Random;

/**
 * The last gap of floor 2: there is one plank too few, so the child has to take a leap of faith.
 * Same idea as the chase at the end of floor 1: a row of random letter keys has to be pressed in order before the time
 * runs out. A wrong key restarts the row, running out of time gives a new row ("your legs freeze"). Nothing can hurt you here,
 * so you can try as often as you like (ESC steps back from the edge). When the row is done the player jumps over the gap.
 *
 * GamePanel feeds it time and key presses and draws the overlay; the scene moves the player itself during the jump.
 */
public final class LeapScene {
    // ---------------------------------------------------------------- balance knobs
    // [LESSON: OOP 1 | Encapsulation]
    // Private state; related fields are managed within this class.
    // [LESSON: DSA | Array]
    // POOL stores indexed int data in a fixed-length array.
    private static final int[] POOL = {KeyEvent.VK_Q, KeyEvent.VK_W, KeyEvent.VK_E, KeyEvent.VK_R, KeyEvent.VK_A, KeyEvent.VK_S,
                                       KeyEvent.VK_D, KeyEvent.VK_F, KeyEvent.VK_Z, KeyEvent.VK_X, KeyEvent.VK_C};
    private static final int COMBO_LEN = 9;                       // keys to press
    private static final double TIME_BASE = 1.8, TIME_PER_KEY = 0.7;   // seconds allowed per row = base + perKey * length
    private static final double INTRO = 1.0;                      // seconds before keys are accepted
    private static final double JUMP_TIME = 0.9;                  // length of the jump itself
    private static final double JUMP_HEIGHT = 46;                 // px the player rises at the top of the arc
    private static final double FOOT_Y = 30;                      // feet offset inside a tile (px from the tile top)
    // the Phantasm that hunts you during the leap (it is ALWAYS there when the map has a crawler)
    private static final double MON_TIME = 9;                    // seconds it needs for the whole route if you never slip
    private static final double CATCH_GAP = 45, RESET_GAP = 300;  // px: claws you at this gap / is shoved back to this gap
    private static final double WRONG_PENALTY = 45, TIMEOUT_PENALTY = 90;   // px it lunges forward
    private static final int CLAW_DAMAGE = 25;                    // player HP is 100
    private static final double GRACE = 3.0;                      // seconds of the row before the first claw
    private static final double CLAW_TIME = 9 * 0.07;

    private static final Font TITLE = GameFonts.ui(15);
    private static final Font KEYF = GameFonts.ui(24);
    private static final Font SMALL = GameFonts.ui(12);
    private static final Font BIG = GameFonts.ui(40);

    private enum Phase { KEYS, JUMP, DONE }

    private final Player player;
    private final boolean hop;
    private final Random rnd;
    private final double sx, sy, ex, ey;           // jump from / to (world px)
    private Phase phase = Phase.KEYS;

    // [LESSON: DSA | Array]
    // combo stores indexed int data in a fixed-length array.
    private int[] combo;
    private int idx, tries;
    private double timeLeft, timeTotal, elapsed, jumpT, flashFail, flashOk;
    private String note = "";

    // ---- monster (null = none on this map)
    private final Monster.Crawler monster;

    // [LESSON: DSA | Array]
    // mx stores indexed double data in a fixed-length array.
    private final double[] mx, my, cum;
    private final double mTotal, monV;
    private double lastMx, lastMy;                              // where the monster is now (world px)
    private double sm, clawT = -1, grace = GRACE, shake;
    private boolean resetAfterClaw;

    /** @param landing the tile you land on, on the far side of the gap */
    public LeapScene(Player player, Point landing, long seed) {
        this(player, landing, null, null, seed, false);
    }

    /** After the leap of faith: an instant hop over the gap (no keys, no monster, no overlay). */
    public static LeapScene hop(Player player, Point landing) {
        return new LeapScene(player, landing, null, null, 0, true);
    }

    public boolean isHop() {
        return hop;
    }

    /** @param route tiles from where the monster starts to the player's tile (may be null = no monster) */
    public LeapScene(Player player, Point landing, Monster.Crawler monster, List<Point> route, long seed) {
        this(player, landing, monster, route, seed, false);
    }

    private LeapScene(Player player, Point landing, Monster.Crawler monster, List<Point> route, long seed, boolean hop) {
        this.player = player;
        this.hop = hop;
        this.monster = (monster != null && route != null && route.size() > 3) ? monster : null;
        int n = this.monster != null ? route.size() : 1;
        mx = new double[n];
        my = new double[n];
        cum = new double[n];
        for (int i = 0; this.monster != null && i < n; i++) {
            mx[i] = route.get(i).x * GameMap.TILE + GameMap.TILE / 2.0;
            my[i] = route.get(i).y * GameMap.TILE + FOOT_Y;
            if (i > 0) cum[i] = cum[i - 1] + Math.hypot(mx[i] - mx[i - 1], my[i] - my[i - 1]);
        }
        mTotal = cum[n - 1];
        monV = mTotal / MON_TIME;
        if (this.monster != null) this.monster.setScripted(true);
        this.rnd = new Random(seed);
        sx = player.getX();
        sy = player.getY();
        ex = landing.x * GameMap.TILE + GameMap.TILE / 2.0;
        ey = landing.y * GameMap.TILE + FOOT_Y;
        if (hop) phase = Phase.JUMP; else newCombo();
    }

    public boolean isComplete() {
        return phase == Phase.DONE;
    }
    public double shake() {
        return shake;
    }
    public double shakeX() {
        return Math.sin(elapsed * 71) * shake * 8;
    }
    public double shakeY() {
        return Math.cos(elapsed * 93) * shake * 8;
    }

    /** Gives the monster its own AI back. Call whenever the scene is over (done, cancelled or the player died). */
    public void end() {
        if (monster != null) monster.setScripted(false);
    }

    /** out = {x, y, dirX, dirY} of the point `arc` px along the monster's route. */
    private void locate(double arc, double[] out) {
        arc = Math.max(0, Math.min(mTotal, arc));
        int i = 1;
        while (i < cum.length - 1 && cum[i] < arc) i++;
        double seg = cum[i] - cum[i - 1], f = seg <= 0 ? 0 : (arc - cum[i - 1]) / seg;
        double dx = mx[i] - mx[i - 1], dy = my[i] - my[i - 1], len = Math.hypot(dx, dy);
        out[0] = mx[i - 1] + dx * f;
        out[1] = my[i - 1] + dy * f;
        out[2] = len <= 0 ? 0 : dx / len;
        out[3] = len <= 0 ? 0 : dy / len;
    }

    private void updateMonster(double dt, CollisionMap col, boolean talking) {
        if (monster == null) return;
        shake = Math.max(0, shake - dt * 2.5);
        boolean alive = player.isAlive();
        if (clawT >= 0) {
            clawT += dt;
            if (clawT >= CLAW_TIME) { clawT = -1; if (resetAfterClaw) { sm = Math.max(0, mTotal - RESET_GAP); resetAfterClaw = false; } }
        } else if (!talking && elapsed >= INTRO) {
            sm += monV * dt;
        }
        if (phase == Phase.KEYS && elapsed >= INTRO && !talking && grace > 0) grace -= dt;
        sm = Math.max(0, Math.min(sm, mTotal - 12));
        if (alive && phase == Phase.KEYS && clawT < 0 && grace <= 0 && mTotal - sm <= CATCH_GAP) {
            clawT = 0;
            resetAfterClaw = true;

            // [LESSON: DSA | Array]
            // a stores indexed double data in a fixed-length array.
            double[] a = new double[4];
            locate(sm, a);
            monster.playClaw(a[2] < 0);
            player.takeDamage(CLAW_DAMAGE);
            Sound.play("jumpscare_flashlight", 1.0);
            flashFail = 1;
            shake = 1;
        }
        double[] a = new double[4];
        locate(sm, a);
        lastMx = a[0];
        lastMy = a[1];
        monster.setPosition(a[0], a[1]);
        if (a[2] != 0) monster.setFacing(a[2] < 0 ? Direction.LEFT : Direction.RIGHT);
        else if (a[3] != 0) monster.setFacing(a[3] < 0 ? Direction.UP : Direction.DOWN);
        monster.setScriptedMoving(clawT < 0);
        monster.update(dt, col);
    }

    /** How many times the child has frozen or slipped so far (GamePanel says a line of fear for each). */
    public int tries() {
        return tries;
    }
    /** Keys of the current row already pressed. */
    public int progress() {
        return idx;
    }
    public int length() {
        return COMBO_LEN;
    }

    public void update(double dt, KeyHandler keys, CollisionMap col) {
        update(dt, keys, col, false);
    }

    /** talking = a line of dialogue is on screen: the keys wait (and the clock) until it has been read. */
    public void update(double dt, KeyHandler keys, CollisionMap col, boolean talking) {
        elapsed += dt;
        flashFail = Math.max(0, flashFail - dt * 2.2);
        flashOk = Math.max(0, flashOk - dt * 2.5);
        if (phase == Phase.KEYS) {
            int code;
            while ((code = keys.pollPressed()) != -1)
                if (elapsed >= INTRO && !talking && isPool(code)) press(code);
            if (elapsed >= INTRO && !talking) {
                timeLeft -= dt;
                if (timeLeft <= 0) { fail("Your legs freeze... again."); lunge(TIMEOUT_PENALTY); newCombo(); }
            }
            player.setInput(0, 0, false, false);
            player.update(dt, col);
            player.setPosition(sx, sy);
        } else if (phase == Phase.JUMP) {
            jumpT = Math.min(1, jumpT + dt / (hop ? 0.55 : JUMP_TIME));
            double dx = ex - sx, dy = ey - sy, len = Math.max(1, Math.hypot(dx, dy));
            player.setInput(dx / len, dy / len, true, false);       // plays the run animation
            player.update(dt, col);
            player.setPosition(sx + dx * jumpT, sy + dy * jumpT - Math.sin(Math.PI * jumpT) * JUMP_HEIGHT);
            player.drainNoises();
            if (jumpT >= 1) { player.setPosition(ex, ey); phase = Phase.DONE; }
        }
        updateMonster(dt, col, talking);
    }

    private static boolean isPool(int code) {
        for (int k : POOL) if (k == code) return true;
        return false;
    }

    private void press(int code) {
        if (code == combo[idx]) {
            idx++;
            if (idx >= combo.length) { phase = Phase.JUMP; flashOk = 1; note = ""; }
        } else {
            idx = 0;
            timeLeft = timeTotal;
            fail("Don't hesitate!");
            lunge(WRONG_PENALTY);
        }
    }

    private void lunge(double px) {
        if (monster != null) sm = Math.min(mTotal - 12, sm + px);
    }

    private void fail(String text) {
        tries++;
        note = text;
        flashFail = 0.6;
    }

    private void newCombo() {
        combo = new int[COMBO_LEN];
        int prev = -1;
        for (int i = 0; i < COMBO_LEN; i++) {
            int k;
            do k = POOL[rnd.nextInt(POOL.length)]; while (k == prev);   // never the same key twice in a row
            combo[i] = k;
            prev = k;
        }
        idx = 0;
        timeTotal = TIME_BASE + TIME_PER_KEY * COMBO_LEN;
        timeLeft = timeTotal;
    }

    /**
     * Marks the Phantasm so it can always be seen, even in the dark or off screen: a red haze with two glowing eyes when it is
     * on screen, a red arrow on the screen edge pointing at it when it is not. Screen space; call after the lighting.
     */
    public void drawMonsterMarker(Graphics2D g, double camX, double camY, double zoom, int sw, int sh) {
        if (monster == null || phase == Phase.DONE) return;
        double sx = (lastMx - camX) * zoom, sy = (lastMy - 30 - camY) * zoom;
        Object aa = g.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        double pulse = 0.5 + 0.5 * Math.sin(elapsed * 8);
        if (sx > 20 && sx < sw - 20 && sy > 20 && sy < sh - 20) {
            for (int k = 4; k >= 1; k--) {
                g.setColor(new Color(200, 20, 20, (int) ((10 + 14 * pulse) * (5 - k))));
                int r = (int) (16 * k * zoom / 1.5);
                g.fillOval((int) sx - r, (int) sy - r, 2 * r, 2 * r);
            }
            g.setColor(new Color(255, 60, 40, (int) (170 + 85 * pulse)));
            g.fillOval((int) sx - 9, (int) sy - 3, 5, 5);
            g.fillOval((int) sx + 4, (int) sy - 3, 5, 5);
        } else {
            double dx = sx - sw / 2.0, dy = sy - sh / 2.0;
            double k = Math.min((sw / 2.0 - 30) / Math.max(1e-6, Math.abs(dx)), (sh / 2.0 - 30) / Math.max(1e-6, Math.abs(dy)));
            double ex = sw / 2.0 + dx * k, ey = sh / 2.0 + dy * k, ang = Math.atan2(dy, dx);
            java.awt.geom.AffineTransform keep = g.getTransform();
            g.translate(ex, ey);
            g.rotate(ang);
            java.awt.Polygon p = new java.awt.Polygon(new int[] {14, -8, -8}, new int[] {0, -10, 10}, 3);
            g.setColor(new Color(0, 0, 0, 170));
            g.fillPolygon(p);
            g.setColor(new Color(230, 50, 40, (int) (170 + 85 * pulse)));
            g.scale(0.8, 0.8);
            g.fillPolygon(p);
            g.setTransform(keep);
        }
        if (aa != null) g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, aa);
    }

    // ================================================================ overlay (screen space)
    public void draw(Graphics2D g, int w, int h) {
        if (hop) return;
        Object aa = g.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(new Color(0, 0, 0, 90));                       // the world dims: it is just you and the edge
        g.fillRect(0, 0, w, h);
        if (flashFail > 0.01) { g.setColor(new Color(170, 0, 0, (int) (90 * Math.min(1, flashFail)))); g.fillRect(0, 0, w, h); }
        if (flashOk > 0.01) { g.setColor(new Color(255, 255, 255, (int) (70 * Math.min(1, flashOk)))); g.fillRect(0, 0, w, h); }

        if (phase == Phase.KEYS) {
            int n = combo.length, box = 50, gap = 10;
            int rowW = n * box + (n - 1) * gap;
            int pw = Math.max(420, rowW + 60), ph = 150, x0 = (w - pw) / 2, y0 = 126;
            Color edge = flashFail > 0.2 ? new Color(220, 70, 60) : new Color(210, 190, 140);
            g.setColor(new Color(0, 0, 0, 200));
            g.fill(new RoundRectangle2D.Double(x0, y0, pw, ph, 16, 16));
            g.setStroke(new BasicStroke(2f));
            g.setColor(edge);
            g.draw(new RoundRectangle2D.Double(x0, y0, pw, ph, 16, 16));
            g.setFont(TITLE);
            g.setColor(new Color(255, 236, 190));
            center(g, "LEAP OF FAITH  -  PRESS THE KEYS IN ORDER", x0 + pw / 2, y0 + 26);

            double pulse = 0.5 + 0.5 * Math.sin(elapsed * 9);
            int kx = x0 + (pw - rowW) / 2, ky = y0 + 40;
            for (int i = 0; i < n; i++) {
                int bx = kx + i * (box + gap);
                boolean done = i < idx, cur = i == idx;
                if (cur) for (int k = 3; k >= 1; k--) {
                    g.setColor(new Color(255, 222, 110, (int) ((20 + 25 * pulse) * (4 - k))));
                    g.fill(new RoundRectangle2D.Double(bx - k * 3, ky - k * 3, box + k * 6, box + k * 6, 14 + k * 3, 14 + k * 3));
                }
                g.setColor(done ? new Color(110, 205, 130) : cur ? new Color(255, 238, 160) : new Color(228, 228, 228));
                g.fill(new RoundRectangle2D.Double(bx, ky, box, box, 12, 12));
                g.setColor(new Color(30, 30, 34));
                g.setFont(KEYF);
                FontMetrics fm = g.getFontMetrics();
                String t = KeyEvent.getKeyText(combo[i]).toUpperCase();
                g.drawString(t, (float) (bx + box / 2.0 - fm.stringWidth(t) / 2.0), (float) (ky + box / 2.0 + (fm.getAscent() - fm.getDescent()) / 2.0));
            }
            int bx = x0 + 30, by = y0 + ph - 38, bw = pw - 60;       // time left for this row
            double f = Math.max(0, Math.min(1, timeLeft / timeTotal));
            g.setColor(new Color(50, 45, 40));
            g.fillRect(bx, by, bw, 10);
            g.setColor(f < 0.3 ? new Color(220, 70, 60) : new Color(235, 200, 90));
            g.fillRect(bx, by, (int) (bw * f), 10);
            g.setColor(new Color(200, 190, 160));
            g.drawRect(bx, by, bw, 10);
            g.setFont(SMALL);
            g.setColor(new Color(170, 160, 140));
            center(g, note.isEmpty() ? "Don't look down. (ESC steps back)" : note, x0 + pw / 2, y0 + ph - 12);

            int cy = y0 + ph + 12;                                    // courage meter
            g.setColor(new Color(0, 0, 0, 170));
            g.fillRoundRect(x0, cy, pw, 16, 8, 8);
            g.setColor(new Color(235, 200, 90, 230));
            g.fillRoundRect(x0 + 2, cy + 2, (int) ((pw - 4) * (idx / (double) n)), 12, 6, 6);
            g.setFont(SMALL);
            g.setColor(Color.WHITE);
            center(g, "COURAGE", x0 + pw / 2, cy + 12);
            if (monster != null) {                                    // danger: fills as the Phantasm closes in
                double danger = 1 - Math.max(0, Math.min(1, (mTotal - sm - CATCH_GAP) / Math.max(1, mTotal - CATCH_GAP)));
                int dy = cy + 24;
                g.setColor(new Color(0, 0, 0, 170));
                g.fillRoundRect(x0, dy, pw, 16, 8, 8);
                g.setColor(new Color(190, 40, 36, 220));
                g.fillRoundRect(x0 + 2, dy + 2, (int) ((pw - 4) * danger), 12, 6, 6);
                g.setColor(Color.WHITE);
                center(g, "THE PHANTASM IS COMING", x0 + pw / 2, dy + 12);
            }
        } else if (phase == Phase.JUMP) {
            g.setFont(BIG);
            g.setColor(new Color(255, 240, 200, 235));
            center(g, "JUMP!", w / 2, 190);
        }
        g.setStroke(new BasicStroke(1f));
        if (aa != null) g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, aa);
    }

    private static void center(Graphics2D g, String text, int cx, int baseline) {
        FontMetrics fm = g.getFontMetrics();
        g.drawString(text, cx - fm.stringWidth(text) / 2, baseline);
    }
}
