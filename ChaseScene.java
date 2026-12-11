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
import java.awt.geom.AffineTransform;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.util.List;
import java.util.Random;

/**
 * The ending of floor 1: a scripted chase. The Phantasm runs along a route behind you; you keep ahead of it by
 * typing key combos (letters only: Q W E R A S D F Z X C) in order. Each solved combo sends you running to the next "room"
 * (one leg of the route). A wrong key restarts the combo and the monster lunges closer; running out of time costs more.
 * If it gets within CATCH_GAP it claws you (CLAW_DAMAGE) and is shoved back. Solve all ROUNDS and the scene is complete.
 *
 * The scene moves the player and the monster itself (no AI, no collision); GamePanel only feeds it time and key presses
 * and draws the overlay. Everything you may want to tune is in the "balance knobs" block.
 */
public final class ChaseScene {
    // ---------------------------------------------------------------- balance knobs
    public static final int ROUNDS = 5;                                  // combos to solve = legs of the route

    // [LESSON: OOP 1 | Encapsulation]
    // Private state; related fields are managed within this class.
    // [LESSON: DSA | Array]
    // COMBO_LEN stores indexed int data in a fixed-length array.
    private static final int[] COMBO_LEN = {3, 3, 4, 4, 5};              // keys in each combo (last one = unlocking the gate)

    // [LESSON: DSA | Array]
    // POOL stores indexed int data in a fixed-length array.
    private static final int[] POOL = {KeyEvent.VK_Q, KeyEvent.VK_W, KeyEvent.VK_E, KeyEvent.VK_R, KeyEvent.VK_A, KeyEvent.VK_S,
                                       KeyEvent.VK_D, KeyEvent.VK_F, KeyEvent.VK_Z, KeyEvent.VK_X, KeyEvent.VK_C};   // letters only, no arrow keys
    private static final double INTRO = 1.2;                             // seconds before the first combo accepts input
    private static final double TIME_BASE = 1.2, TIME_PER_KEY = 0.55;     // seconds allowed per combo = base + perKey * length
    private static final double BURST = 340, CREEP = 45, CREEP_FRAC = 0.35;   // px/s: sprint after a solved combo / stumble while waiting
    private static final double MON_LEG_TIME = 2.6;                      // the monster covers one leg of the route in this many seconds
    private static final double CATCH_GAP = 45, RESET_GAP = 170;         // px: claws you at this gap / is shoved back to this gap
    private static final double WRONG_PENALTY = 60, TIMEOUT_PENALTY = 120;   // px the monster lunges forward
    private static final int CLAW_DAMAGE = 30;                           // player HP is 100
    private static final double GRACE = 2.5;                             // no claws during the first seconds
    private static final double CLAW_TIME = 9 * 0.07;                    // length of the claw animation
    private static final double FOOT_Y = 30;                             // feet offset inside a tile (px from the tile top)

    private static final Font TITLE = GameFonts.ui(15);
    private static final Font KEYF = GameFonts.ui(26);
    private static final Font SMALL = GameFonts.ui(12);
    private static final Font BIG = GameFonts.ui(46);

    // ---------------------------------------------------------------- state
    private final Player player;
    private final Monster.Crawler monster;
    private final Random rnd;

    // [LESSON: DSA | Array]
    // px stores indexed double data in a fixed-length array.
    private final double[] px, py, cum;          // route polyline (world px) and its cumulative length
    private final double total, sStart, legLen, monV;

    private double s, sm, allowedEnd;            // arc positions of the player / the monster / how far the player may run now
    private int round, idx;

    // [LESSON: DSA | Array]
    // combo stores indexed int data in a fixed-length array.
    private int[] combo;
    private double timeLeft, timeTotal, elapsed, grace = GRACE, clawT = -1;
    private double flashFail, flashOk, shake;
    private boolean allDone, complete, resetAfterClaw;

    /**
     * @param route      tiles from where the monster starts, through the player's tile, to the end of the chase
     * @param startIndex index in `route` of the player's tile (the tiles before it are the monster's head start)
     */
    public ChaseScene(Player player, Monster.Crawler monster, List<Point> route, int startIndex, long seed) {
        this.player = player;
        this.monster = monster;
        this.rnd = new Random(seed);
        int n = route.size();
        px = new double[n];
        py = new double[n];
        cum = new double[n];
        for (int i = 0; i < n; i++) {
            px[i] = route.get(i).x * GameMap.TILE + GameMap.TILE / 2.0;
            py[i] = route.get(i).y * GameMap.TILE + FOOT_Y;
            if (i > 0) cum[i] = cum[i - 1] + Math.hypot(px[i] - px[i - 1], py[i] - py[i - 1]);
        }
        total = cum[n - 1];
        sStart = cum[Math.max(0, Math.min(n - 1, startIndex))];
        legLen = Math.max(1, (total - sStart) / ROUNDS);
        monV = legLen / MON_LEG_TIME;
        s = sStart;
        allowedEnd = sStart;
        sm = 0;
        monster.setScripted(true);
        newCombo();
    }

    // ================================================================ queries
    public boolean isComplete() {
        return complete;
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

    /** Gives the monster its own AI back (calm, unaware). Call when the scene is over for any reason. */
    public void end() {
        monster.setScripted(false);
    }

    // ================================================================ update
    public void update(double dt, KeyHandler keys, CollisionMap col) {
        elapsed += dt;
        if (grace > 0) grace -= dt;
        flashFail = Math.max(0, flashFail - dt * 2.2);
        flashOk = Math.max(0, flashOk - dt * 2.5);
        shake = Math.max(0, shake - dt * 2.5);
        boolean live = player.isAlive();

        // ---- key presses (modifier keys and anything outside the pool are ignored, so they never count as a mistake)
        int code;
        while ((code = keys.pollPressed()) != -1)
            if (live && elapsed >= INTRO && !allDone && isPool(code)) press(code);

        // ---- the clock only runs while the player is waiting for the next combo (not during the sprint after a solved one)
        if (live && elapsed >= INTRO && !allDone && allowedEnd - s < 8) {
            timeLeft -= dt;
            if (timeLeft <= 0) { fail(TIMEOUT_PENALTY); newCombo(); }
        }

        // ---- player: sprints to the end of the unlocked leg, then stumbles a little further while the next combo is typed
        if (live) {
            double target, v;
            if (s < allowedEnd - 0.5) { target = allowedEnd; v = Math.max(CREEP, Math.min(BURST, (allowedEnd - s) * 2.5)); }
            else { target = allDone ? total : Math.min(total, allowedEnd + CREEP_FRAC * legLen); v = CREEP; }
            if (s < target) s = Math.min(target, s + v * dt);
            if (allDone && s >= total - 0.5) complete = true;
        }

        // ---- monster: follows along the route, never overtakes; pauses while clawing
        if (clawT >= 0) {
            clawT += dt;
            if (clawT >= CLAW_TIME) {
                clawT = -1;
                if (resetAfterClaw) { sm = Math.max(0, s - RESET_GAP); resetAfterClaw = false; }
            }
        } else {
            sm += monV * dt;
        }
        sm = Math.max(0, Math.min(sm, s - 12));

        if (live && clawT < 0 && grace <= 0 && s - sm <= CATCH_GAP) {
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

        // ---- apply the positions (the player's own update still runs so the run animation plays)
        double[] a = new double[4];
        if (live) {
            locate(s, a);
            player.setInput(a[2], a[3], true, false);
            player.update(dt, col);
            player.setPosition(a[0], a[1]);
            player.drainNoises();                                // the scene needs no footstep noise
        } else {
            player.update(dt, col);                              // death animation
        }
        locate(sm, a);
        monster.setPosition(a[0], a[1]);
        if (a[2] != 0) monster.setFacing(a[2] < 0 ? Direction.LEFT : Direction.RIGHT);
        else if (a[3] != 0) monster.setFacing(a[3] < 0 ? Direction.UP : Direction.DOWN);
        monster.setScriptedMoving(clawT < 0);
        monster.update(dt, col);
    }

    private static boolean isPool(int code) {
        for (int k : POOL) if (k == code) return true;
        return false;
    }

    private void press(int code) {
        if (code == combo[idx]) {
            idx++;
            if (idx >= combo.length) success();
        } else {
            idx = 0;
            fail(WRONG_PENALTY);
        }
    }

    private void success() {
        round++;
        allowedEnd = round >= ROUNDS ? total : Math.min(total, sStart + round * legLen);
        flashOk = 0.6;
        if (round >= ROUNDS) allDone = true; else newCombo();
    }

    private void fail(double penalty) {
        sm = Math.min(s - 12, sm + penalty);                      // the monster lunges closer
        flashFail = 0.6;
        shake = Math.max(shake, 0.6);
    }

    private void newCombo() {
        int len = COMBO_LEN[Math.min(round, COMBO_LEN.length - 1)];
        combo = new int[len];
        int prev = -1;
        for (int i = 0; i < len; i++) {
            int k;
            do k = POOL[rnd.nextInt(POOL.length)]; while (k == prev);   // never the same key twice in a row
            combo[i] = k;
            prev = k;
        }
        idx = 0;
        timeTotal = TIME_BASE + TIME_PER_KEY * len;
        timeLeft = timeTotal;
    }

    /** out = {x, y, dirX, dirY} of the point `arc` px along the route (clamped to its ends). */
    private void locate(double arc, double[] out) {
        arc = Math.max(0, Math.min(total, arc));
        int i = 1;
        while (i < cum.length - 1 && cum[i] < arc) i++;
        double seg = cum[i] - cum[i - 1];
        double t = seg <= 0 ? 0 : (arc - cum[i - 1]) / seg;
        double dx = px[i] - px[i - 1], dy = py[i] - py[i - 1], len = Math.hypot(dx, dy);
        out[0] = px[i - 1] + dx * t;
        out[1] = py[i - 1] + dy * t;
        out[2] = len <= 0 ? 0 : dx / len;
        out[3] = len <= 0 ? 0 : dy / len;
    }

    // ================================================================ overlay
    /** Draws the key prompt, the timer and the danger meter (screen space). Call after the HUD. */
    public void draw(Graphics2D g, int w, int h) {
        Object aa = g.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

        if (flashFail > 0.01) {                                   // red flash when you slip or get clawed
            g.setColor(new Color(170, 0, 0, (int) (110 * Math.min(1, flashFail))));
            g.fillRect(0, 0, w, h);
        }

        int n = allDone ? 0 : combo.length, box = 56, gap = 12;
        int rowW = n * box + Math.max(0, n - 1) * gap;
        int pw = Math.max(380, rowW + 60), ph = 150, x0 = (w - pw) / 2, y0 = 126;

        Color edge = flashFail > 0.2 ? new Color(220, 70, 60) : flashOk > 0.2 ? new Color(120, 220, 140) : new Color(210, 190, 140);
        g.setColor(new Color(0, 0, 0, 195));
        g.fill(new RoundRectangle2D.Double(x0, y0, pw, ph, 16, 16));
        g.setStroke(new BasicStroke(2f));
        g.setColor(edge);
        g.draw(new RoundRectangle2D.Double(x0, y0, pw, ph, 16, 16));

        g.setFont(TITLE);
        g.setColor(new Color(255, 236, 190));
        centerText(g, allDone ? "GO GO GO!" : "ROOM " + (round + 1) + " / " + ROUNDS + "   -   PRESS THE KEYS IN ORDER", x0 + pw / 2, y0 + 26);

        double pulse = 0.5 + 0.5 * Math.sin(elapsed * 9);
        int kx = x0 + (pw - rowW) / 2, ky = y0 + 42;
        for (int i = 0; i < n; i++) {
            int bx = kx + i * (box + gap);
            boolean done = i < idx, cur = i == idx;
            if (cur) {                                            // glow around the key to press next
                for (int k = 3; k >= 1; k--) {
                    g.setColor(new Color(255, 222, 110, (int) ((20 + 25 * pulse) * (4 - k))));
                    g.fill(new RoundRectangle2D.Double(bx - k * 3, ky - k * 3, box + k * 6, box + k * 6, 14 + k * 3, 14 + k * 3));
                }
            }
            g.setColor(done ? new Color(110, 205, 130) : cur ? new Color(255, 238, 160) : new Color(228, 228, 228));
            g.fill(new RoundRectangle2D.Double(bx, ky, box, box, 12, 12));
            g.setColor(new Color(30, 30, 34));
            glyph(g, combo[i], bx + box / 2.0, ky + box / 2.0, box * 0.30);
        }

        if (!allDone) {                                           // time left for this combo
            int bx = x0 + 30, by = y0 + ph - 38, bw = pw - 60;
            double f = Math.max(0, Math.min(1, timeLeft / timeTotal));
            g.setColor(new Color(50, 45, 40));
            g.fillRect(bx, by, bw, 10);
            g.setColor(f < 0.3 ? new Color(220, 70, 60) : new Color(235, 200, 90));
            g.fillRect(bx, by, (int) (bw * f), 10);
            g.setColor(new Color(200, 190, 160));
            g.drawRect(bx, by, bw, 10);
            g.setFont(SMALL);
            g.setColor(new Color(170, 160, 140));
            centerText(g, "a wrong key restarts the combo", x0 + pw / 2, y0 + ph - 12);
        }

        // danger meter: fills as the Phantasm closes in
        double danger = 1 - Math.max(0, Math.min(1, (s - sm - CATCH_GAP) / 300.0));
        int dy = y0 + ph + 12;
        g.setColor(new Color(0, 0, 0, 170));
        g.fillRoundRect(x0, dy, pw, 16, 8, 8);
        g.setColor(new Color(190, 40, 36, 220));
        g.fillRoundRect(x0 + 2, dy + 2, (int) ((pw - 4) * danger), 12, 6, 6);
        g.setFont(SMALL);
        g.setColor(Color.WHITE);
        centerText(g, "DANGER", x0 + pw / 2, dy + 12);

        if (elapsed < INTRO + 0.6) {                              // big "RUN!" at the start
            float a = (float) Math.max(0, Math.min(1, (INTRO + 0.6 - elapsed) / 0.6));
            g.setFont(BIG);
            g.setColor(new Color(200, 30, 24, (int) (255 * a)));
            centerText(g, "RUN!", w / 2, y0 - 14);
        }
        g.setStroke(new BasicStroke(1f));
        if (aa != null) g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, aa);
    }

    private static void centerText(Graphics2D g, String text, int cx, int baseline) {
        FontMetrics fm = g.getFontMetrics();
        g.drawString(text, cx - fm.stringWidth(text) / 2, baseline);
    }

    /** An arrow for the arrow keys, the letter for the others, centred on (cx, cy). */
    private void glyph(Graphics2D g, int code, double cx, double cy, double r) {
        if (code == KeyEvent.VK_UP || code == KeyEvent.VK_DOWN || code == KeyEvent.VK_LEFT || code == KeyEvent.VK_RIGHT) {
            Path2D.Double p = new Path2D.Double();
            p.moveTo(0, -r);
            p.lineTo(r * 0.95, r * 0.05);
            p.lineTo(r * 0.38, r * 0.05);
            p.lineTo(r * 0.38, r);
            p.lineTo(-r * 0.38, r);
            p.lineTo(-r * 0.38, r * 0.05);
            p.lineTo(-r * 0.95, r * 0.05);
            p.closePath();
            double ang = code == KeyEvent.VK_UP ? 0 : code == KeyEvent.VK_RIGHT ? Math.PI / 2 : code == KeyEvent.VK_DOWN ? Math.PI : -Math.PI / 2;
            AffineTransform at = AffineTransform.getTranslateInstance(cx, cy);
            at.rotate(ang);
            p.transform(at);
            g.fill(p);
        } else {
            g.setFont(KEYF);
            FontMetrics fm = g.getFontMetrics();
            String t = KeyEvent.getKeyText(code).toUpperCase();
            g.drawString(t, (float) (cx - fm.stringWidth(t) / 2.0), (float) (cy + (fm.getAscent() - fm.getDescent()) / 2.0));
        }
    }
}
