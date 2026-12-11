package filecode;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Composite;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.RadialGradientPaint;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * HOSPITAL (Hospital004): the last level. A "fake happy ending" that shatters, then a timed escape through a decaying
 * hospital maze with the Phantasm (the fear of failure) behind you, and finally the real awakening.
 *
 *   GOLD    warm golden-hour ward, the family smiles at your bedside            (player frozen, dialogue)
 *   GLITCH  the family never moves, the walls start to bleed                    (static, flicker)
 *   SHATTER white flash, everything decays, the Phantasm screams
 *   RUN     countdown timer + Phantasm chase. SPACE hops low obstacles (broken glass, IV poles, tubes), E topples a
 *           filing cabinet behind you (it blocks the corridor and stuns/slows the Phantasm for a few seconds).
 *           Timer at 0 or the Phantasm touching you = captured (jumpscare, game over, CONTINUE retries from here).
 *   CLIMAX  the dead end: you stop running and face it. "I'm afraid. And that's okay."
 *   WAKE    white light, heart monitor, the family's voices. Sets the flag "hospital_reached" (ends the game).
 * GamePanel feeds it every frame (see the hooks there); the maze data below was generated together with hospital004.tmj.
 */
public final class HospitalRun {
    // [LESSON: OOP 4 | Abstraction]
    // Defines a contract that implementing objects must fulfill.
    public interface Host {
        void say(String... lines);
        void toast(String text);
        void sound(String name, double volume);
        void flag(String name);
        /** The Phantasm got you: GamePanel plays the jumpscare and kills the player. */
        void caught();
        boolean talking();
    }

    // [LESSON: OOP 1 | Encapsulation]
    // Private state; related fields are managed within this class.
    private static final int T = 50;

    // ------------------------------------------------------------------ generated layout (tiles)
    public static final Point START = new Point(4, 73);
    public static final Point EXIT = new Point(74, 2);
    public static final Rectangle EXIT_ZONE = new Rectangle(EXIT.x, EXIT.y, 2, 2);          // the dead end
    private static final int ROUTE_TILES = 193;                                          // shortest route start -> exit
    /** Low obstacles: tile A, tile B (the two tiles of a corridor cross-section), axis (0 = you cross it moving left/right, 1 = up/down). */
    // [LESSON: DSA | 2D array]
    // HOPS stores indexed int data in nested arrays.
    private static final int[][] HOPS = {
        {17, 64, 18, 64, 1},
        {28, 62, 28, 63, 0},
        {29, 70, 30, 70, 1},
        {38, 61, 39, 61, 1},
        {49, 59, 49, 60, 0},
        {62, 55, 63, 55, 1},
        {67, 44, 67, 45, 0},
        {59, 34, 60, 34, 1},
        {65, 25, 66, 25, 1},
        {74, 19, 75, 19, 1},
        {74, 7, 75, 7, 1}};
    /** Filing cabinets: standing on tile A; toppled it also covers tile B. */
    // [LESSON: DSA | 2D array]
    // CABS stores indexed int data in nested arrays.
    private static final int[][] CABS = {
        {22, 59, 22, 60, 0},
        {26, 67, 27, 67, 1},
        {34, 65, 34, 66, 0},
        {43, 62, 43, 63, 0},
        {58, 59, 58, 60, 0},
        {65, 49, 66, 49, 1},
        {64, 39, 64, 38, 0},
        {61, 27, 61, 26, 0},
        {71, 25, 72, 25, 1},
        {73, 11, 73, 12, 0}};
    /** Single-tile obstacles (gurneys, wheelchairs, carts): solid for you, the Phantasm walks straight through them. */
    // [LESSON: DSA | 2D array]
    // DODGE stores indexed int data in nested arrays.
    private static final int[][] DODGE = {{9, 65}, {11, 65}, {71, 6}, {60, 21}, {45, 36}, {54, 6}, {66, 35}, {14, 47}, {71, 14}, {6, 9}, {39, 2}, {6, 48}, {72, 69}, {54, 38}, {56, 62}, {57, 27}, {9, 17}, {9, 47}, {5, 12}, {8, 59}, {35, 33}, {24, 42}, {74, 27}, {17, 5}, {15, 32}, {26, 59}, {56, 38}, {21, 21}, {75, 36}, {59, 63}, {2, 8}, {14, 71}, {72, 72}, {45, 26}, {33, 8}, {56, 54}, {56, 65}, {48, 5}, {14, 11}, {8, 69}, {41, 68}, {21, 72}, {68, 8}, {8, 29}, {59, 47}, {44, 50}, {38, 50}, {48, 9}, {18, 71}, {9, 53}, {71, 74}, {6, 62}, {18, 53}, {35, 27}, {50, 39}, {23, 33}, {20, 23}, {51, 20}, {51, 33}, {53, 15}, {62, 17}};
    /** The parents at the bedside: hosp_mom / hosp_dad (smiling) and the *_creepy versions that show up when the illusion glitches. */
    private static final boolean SHOW_FAMILY = true;

    // [LESSON: DSA | Array]
    // MOM stores indexed double data in a fixed-length array.
    private static final double[] MOM = {5.5, 72.6}, DAD = {5.5, 74.5};                    // the family at the bedside (tile coordinates)

    // ------------------------------------------------------------------ script
    // [LESSON: DSA | Array]
    // GOLD_LINES stores indexed String data in a fixed-length array.
    private static final String[] GOLD_LINES = {
        "...Light. Warm, golden light.",
        "A bed. Clean sheets. The air smells like... summer.",
        "Mom? Dad? ...You're here. You're really here.",
        "I woke up. I finally woke up. It's over."};

    // [LESSON: DSA | Array]
    // GLITCH_LINES stores indexed String data in a fixed-length array.
    private static final String[] GLITCH_LINES = {
        "Mom? Dad? Why aren't you saying anything?",
        "They're smiling. They have been smiling the same way for a long time.",
        "The walls... the walls are bleeding."};

    // [LESSON: DSA | Array]
    // RUN_LINES stores indexed String data in a fixed-length array.
    private static final String[] RUN_LINES = {
        "This isn't real. It was never real.",
        "RUN! Find the way out of the east wing, before it catches me!"};

    // [LESSON: DSA | Array]
    // CLIMAX_1 stores indexed String data in a fixed-length array.
    private static final String[] CLIMAX_1 = {
        "A dead end. No door. No stairs. Just a wall.",
        "And it's right behind me."};

    // [LESSON: DSA | Array]
    // CLIMAX_2 stores indexed String data in a fixed-length array.
    private static final String[] CLIMAX_2 = {
        "Why do I keep running?",
        "Because I'm afraid. Afraid I'll fail them. Afraid I was never enough.",
        "You were never chasing me. You were me.",
        "...I'm tired of running. I'm afraid. And that's allowed."};

    // [LESSON: DSA | Array]
    // WAKE_LINES stores indexed String data in a fixed-length array.
    private static final String[] WAKE_LINES = {
        "Beep... beep... beep.",
        "Light. Real light. It stings.",
        "'She's waking up! Honey? Can you hear me? Honey?!'",
        "Mom. Dad. It's really you this time.",
        "...I'm awake."};

    private enum Phase { NONE, GOLD, GLITCH, SHATTER, RUN, CAUGHT, CLIMAX, WAKE, DONE }

    // ------------------------------------------------------------------ state
    private static boolean introSeen;                      // after the first time, a retry skips the golden scene
    public static void newGame() {
        introSeen = false;
    }
    private Host host;
    private CollisionMap col, pcol;                        // pcol = what the Phantasm sees (walls only)

    // [LESSON: DSA | 2D array]
    // dExit stores indexed int data in nested arrays.
    private int[][] dExit;
    private Phase phase = Phase.NONE;
    private double pt, clock;
    private int stage;
    private double timer, timerMax, elapsed;

    // [LESSON: DSA | Array]
    // toppled stores indexed boolean data in a fixed-length array.
    private boolean[] toppled, smashed;

    // [LESSON: DSA | Array]
    // fallT stores indexed double data in a fixed-length array.
    private double[] fallT;
    // phantasm
    private double lastPhX, lastPhY;
    private int face = 3;
    private double phX, phY, phAlpha = 1, smashT, repath, phStun;
    private int smashIdx = -1, pathIdx;

    // [LESSON: DSA | ArrayList]
    // Resizable, ordered list.
    private List<Point> path = new ArrayList<>();
    private boolean phVisible;
    // hop
    private double hopT = -1, hopFx, hopFy, hopTx, hopTy;
    private boolean nearHop, nearCab, cabOk;
    // guidance
    private List<Point> route = new ArrayList<>();
    private double routeT;
    private double playerX, playerY;
    private double flash, whiteout, caughtT;
    private final Random rnd = new Random();
    private BufferedImage imgAttack, imgPhantasm, imgMom, imgDad, imgMomC, imgDadC, imgCab, imgCabH, imgCabV;
    private boolean killed;
    private boolean loaded;

    // ------------------------------------------------------------------ setup
    public void attach(CollisionMap collision) {
        this.col = collision;
        pcol = new CollisionMap(col.getCols(), col.getRows());
        for (int r = 0; r < col.getRows(); r++)
            for (int c = 0; c < col.getCols(); c++) if (col.isSolidTile(c, r)) pcol.setSolid(c, r, true);
        for (int[] h : HOPS) { pcol.setSolid(h[0], h[1], false); pcol.setSolid(h[2], h[3], false); }
        for (int[] d : DODGE) pcol.setSolid(d[0], d[1], false);
        for (int[] c : CABS) pcol.setSolid(c[0], c[1], false);
        dExit = pcol.distanceField(EXIT.x, EXIT.y);
        toppled = new boolean[CABS.length];
        smashed = new boolean[CABS.length];
        fallT = new double[CABS.length];
        dustT = new double[CABS.length];
        landed = new boolean[CABS.length];
    }

    /** True from the climax on: the screen is white, so GamePanel hides every bar, icon and prompt and shows only the dialogue. */
    public boolean whiteScreen() {
        return whiteout > 0.5 && (phase == Phase.CLIMAX || phase == Phase.WAKE || phase == Phase.DONE);
    }

    public boolean active() {
        return phase != Phase.NONE && phase != Phase.DONE;
    }
    public boolean freeze() {
        return hopT >= 0 || phase == Phase.GOLD || phase == Phase.GLITCH || phase == Phase.SHATTER || phase == Phase.CLIMAX
                || phase == Phase.WAKE || phase == Phase.CAUGHT || pushT > 0.02 && phase == Phase.RUN;
    }
    /** GamePanel: is E being held right now (toppling a cabinet takes a held push). */
    public void setHeld(boolean held) {
        eHeld = held;
    }
    public boolean running() {
        return phase == Phase.RUN;
    }
    public double timeLeft() {
        return timer;
    }

    /** The player has just arrived at the hospital (new game, from the library exit, or from CONTINUE). */
    public void begin(Host h, double px, double py) {
        host = h;
        for (int i = 0; i < CABS.length; i++) {
            toppled[i] = false;
            smashed[i] = false;
            fallT[i] = 0;
            dustT[i] = 0;
            landed[i] = false;
            col.setSolid(CABS[i][0], CABS[i][1], true);
            col.setSolid(CABS[i][2], CABS[i][3], false);
        }
        hopT = -1;
        flash = 0;
        whiteout = 0;
        caughtT = 0;
        killed = false;
        phVisible = false;
        phAlpha = 1;
        smashT = 0;
        phStun = 0;
        smashIdx = -1;
        route.clear();
        routeT = 0;
        stage = 0;
        pt = 0;
        timerMax = Math.max(60, Math.min(110, ROUTE_TILES * T / 135.0 + 16));    // about a minute for a ~95 tile route
        timer = timerMax;
        elapsed = 0;
        phase = introSeen ? Phase.SHATTER : Phase.GOLD;
        introSeen = true;
    }

    /** Debug/skip: jump straight into the chase. */
    public void startRunNow(Host h) {
        host = h;
        phase = Phase.RUN;
        stage = 0;
        startRun();
    }

    private void load() {
        if (loaded) return;
        loaded = true;
        imgAttack = Cabinet.loadSprite("/assets/sprites/phantasm_attack.png");
        imgPhantasm = Cabinet.loadSprite("/assets/sprites/phantasm.png");
        imgMom = Cabinet.loadSprite("/assets/sprites/hosp_mom.png");
        imgDad = Cabinet.loadSprite("/assets/sprites/hosp_dad.png");
        imgMomC = Cabinet.loadSprite("/assets/sprites/hosp_mom_creepy.png");
        imgDadC = Cabinet.loadSprite("/assets/sprites/hosp_dad_creepy.png");
        imgCab = Cabinet.loadSprite("/assets/sprites/hosp_cabinet.png");
        imgCabH = Cabinet.loadSprite("/assets/sprites/hosp_cabinet_h.png");
        imgCabV = Cabinet.loadSprite("/assets/sprites/hosp_cabinet_v.png");
        imgFurn[0] = Cabinet.loadSprite("/assets/sprites/hosp_locker.png");
        imgFurn[1] = Cabinet.loadSprite("/assets/sprites/hosp_tray.png");
        imgFurn[2] = Cabinet.loadSprite("/assets/sprites/hosp_medcab.png");
        if (imgPhantasm == null || imgFurn[0] == null || imgFurn[1] == null || imgFurn[2] == null)
            System.err.println("[Hospital] MISSING sprites in assets/sprites: copy phantasm.png and hosp_locker/hosp_tray/hosp_medcab.png (using plain shapes instead)");
    }

    private void next(Phase p) {
        phase = p;
        pt = 0;
        stage = 0;
    }

    // ------------------------------------------------------------------ update
    /**
     * @param hopKey SPACE pressed this frame (only when no dialogue is on screen)
     * @param eKey   E pressed this frame; returns true in consumedE[0] if it was used here
     */
    public boolean update(double dt, Player p, boolean hopKey, boolean eKey) {
        if (phase == Phase.NONE || phase == Phase.DONE) return false;
        clock += dt;
        pt += dt;
        playerX = p.getX();
        playerY = p.getY();
        if (flash > 0) flash = Math.max(0, flash - dt * 1.4);
        boolean usedE = false;
        switch (phase) {
            case GOLD:
                if (stage == 0 && pt > 1.2) { host.say(GOLD_LINES); stage = 1; }
                else if (stage == 1 && !host.talking() && pt > 2.5) next(Phase.GLITCH);
                break;
            case GLITCH:
                if (stage == 0 && pt > 0.4) { host.sound("jumpscare_flashlight", 0.6); host.say(GLITCH_LINES); stage = 1; }
                else if (stage == 1 && !host.talking() && pt > 2.5) next(Phase.SHATTER);
                break;
            case SHATTER:
                if (stage == 0) { stage = 1; flash = 1; host.sound("scream", 0.8); }
                if (pt > 1.6) { startRun(); }
                break;
            case RUN:
                usedE = updateRun(dt, p, hopKey, eKey);
                break;
            case CLIMAX:
                updateClimax(dt, p);
                break;
            case WAKE:
                whiteout = Math.min(1, whiteout + dt * 0.5);
                if (stage == 0 && pt > 1.5) { host.sound("hospital_beep", 0.8); host.say(WAKE_LINES); stage = 1; }
                else if (stage == 1 && !host.talking() && pt > 4) { host.flag("hospital_reached"); stage = 2; phase = Phase.DONE; }
                break;
            case CAUGHT:
                caughtT += dt;
                if (!killed && caughtT >= 1.6) { killed = true; host.caught(); }
                break;
            default:
        }
        return usedE;
    }

    private void startRun() {
        phase = Phase.RUN;
        pt = 0;
        stage = 0;
        elapsed = 0;
        timer = timerMax;
        scareArmed = true;
        scareFlag = false;
        BackGroundMusic.play("/assets/audio/hospital_chase.wav");        // chase music loops until the dead end

        // [LESSON: DSA | 2D array]
        // d stores indexed int data in nested arrays.
        int[][] d = pcol.distanceField(START.x, START.y);
        Point best = null;
        double bs = 1e9;
        for (int r = 0; r < pcol.getRows(); r++)
            for (int c = 0; c < pcol.getCols(); c++) {
                if (d[r][c] < 14 || d[r][c] > 26 || dExit[r][c] < 0) continue;
                if (dExit[r][c] <= dExit[START.y][START.x] + 4) continue;       // always BEHIND you, never on the way to the exit
                double s = Math.abs(d[r][c] - 18) + rnd.nextDouble();
                if (s < bs) { bs = s; best = new Point(c, r); }
            }
        if (best == null) best = new Point(START.x + 8, START.y);
        phX = best.x * T + T / 2.0;
        phY = best.y * T + T - 6;
        phVisible = true;
        phAlpha = 1;
        path.clear();
        pathIdx = 0;
        repath = 0;
        host.say(RUN_LINES);
    }

    private boolean updateRun(double dt, Player p, boolean hopKey, boolean eKey) {
        elapsed += dt;
        timer -= dt;
        // ---- hop
        if (hopT >= 0) {
            hopT += dt;
            double u = Math.min(1, hopT / 0.42);
            p.setPosition(hopFx + (hopTx - hopFx) * u, hopFy + (hopTy - hopFy) * u);
            if (u >= 1) { hopT = -1; host.sound("hop_land", 0.8); }
        } else if (hopKey) tryHop(p);
        nearHop = hopT < 0 && hopTarget(p) != null;
        // ---- topple
        int ck = cabinetFor(p);
        nearCab = ck >= 0;
        cabOk = false;
        focusCab = ck;
        boolean usedE = false;
        if (ck >= 0) {
            cabOk = true;
            if (pushIdx != ck) { pushIdx = ck; pushT = 0; }
            if (eHeld || eKey) {                                     // hold E: it strains, and the Phantasm keeps coming
                pushT += dt / PUSH_TIME;
                usedE = true;
                if (pushT >= 1) { pushT = 0; pushIdx = -1; topple(ck); unstick(p); }
            } else pushT = Math.max(0, pushT - dt * 2.5);
        } else if (eKey && cabinetNear(p) >= 0) {
            host.toast("Get past it first, then topple it behind you.");
            usedE = true;
        }
        lastPx = p.getX();
        lastPy = p.getY();
        if (ck < 0) pushT = Math.max(0, pushT - dt * 2.5);
        for (int i = 0; i < CABS.length; i++) if (toppled[i]) {
            if (fallT[i] < 1) fallT[i] = Math.min(1, fallT[i] + dt * 1.8);
            if (fallT[i] >= 0.8) {
                dustT[i] += dt;
                if (!landed[i]) { landed[i] = true; spill(i, false); shakeT = 0.4; host.sound("cabinet_crash", 0.5); }
            }
        }
        updateBits(dt);
        unstick(p);
        // ---- guidance route
        routeT -= dt;
        if (routeT <= 0) {
            routeT = 0.5;
            route = pcol.findPath(p.getTileCol(), p.getTileRow(), EXIT.x, EXIT.y);
        }
        // ---- reached the dead end?
        if (EXIT_ZONE.contains(p.getTileCol(), p.getTileRow())) { BackGroundMusic.stop(); hbGap0 = 0; next(Phase.CLIMAX); return usedE; }
        // ---- phantasm
        updatePhantasm(dt, p);
        double dist = Math.hypot(phX - p.getX(), phY - p.getY());
        if (dist < 30 && phStun <= 0 && smashT <= 0) { captured(p); return usedE; }
        if (scareArmed && dist < SCARE_DIST && phStun <= 0 && phVisible) { scareArmed = false; scareFlag = true; }   // the ghost face, well before it can hit
        else if (dist > SCARE_DIST * 2) scareArmed = true;
        if (timer <= 0) { phX = p.getX(); phY = p.getY(); captured(p); }
        return usedE;
    }

    /** The Phantasm gets you: it lunges up to the camera with a scream, THEN the player dies (nothing else kills you here). */
    private void captured(Player p) {
        phase = Phase.CAUGHT;
        pt = 0;
        caughtT = 0;
        killed = false;
        BackGroundMusic.stop();
        phX = p.getX();
        phY = p.getY() + 4;
        phVisible = true;
        phAlpha = 1;
        flash = 0.7;
        host.sound("scream", 1.0);
    }

    public boolean shaking() {
        return phase == Phase.CAUGHT || shakeT > 0;
    }
    public double shakeX() {
        return (rnd.nextDouble() * 2 - 1) * (phase == Phase.CAUGHT ? 16 : 4);
    }
    public double shakeY() {
        return (rnd.nextDouble() * 2 - 1) * (phase == Phase.CAUGHT ? 16 : 4);
    }

    private void updatePhantasm(double dt, Player p) {
        if (phStun > 0) { phStun -= dt; return; }
        if (smashT > 0) {
            smashT -= dt;
            if (smashT <= 0 && smashIdx >= 0) {
                smashed[smashIdx] = true;
                spill(smashIdx, true);
                shakeT = 0.3;
                col.setSolid(CABS[smashIdx][0], CABS[smashIdx][1], false);
                col.setSolid(CABS[smashIdx][2], CABS[smashIdx][3], false);
                smashIdx = -1;
            }
            return;
        }
        repath -= dt;
        int pc = (int) (phX / T), pr = (int) ((phY - 4) / T);
        if (repath <= 0) {
            path = pcol.findPath(pc, pr, p.getTileCol(), p.getTileRow());
            pathIdx = path.size() > 1 ? 1 : 0;
            repath = 0.4;
        }
        if (pathIdx >= path.size()) return;
        Point n = path.get(pathIdx);
        for (int i = 0; i < CABS.length; i++)                      // a fallen cabinet in the way: it smashes it (a few seconds lost)
            if (toppled[i] && !smashed[i] && ((n.x == CABS[i][0] && n.y == CABS[i][1]) || (n.x == CABS[i][2] && n.y == CABS[i][3]))) {
                smashT = 3.2;
                smashIdx = i;
                host.sound("cabinet_crash", 0.6);
                return;
            }
        double tx = n.x * T + T / 2.0, ty = n.y * T + T - 6;
        double speed = 118 + 85 * Math.min(1, elapsed / timerMax);
        double gap = Math.hypot(phX - p.getX(), phY - p.getY());
        if (gap > 22 * T) speed *= 1.6;                              // never lets you get comfortable
        double dx = tx - phX, dy = ty - phY, len = Math.hypot(dx, dy);
        double step = speed * dt;
        if (len <= step) { phX = tx; phY = ty; pathIdx++; }
        else { phX += dx / len * step; phY += dy / len * step; }
    }

    // ---- hop
    private int[] hopTarget(Player p) {
        int dx = 0, dy = 0;
        switch (p.getFacing()) {
            case LEFT: dx = -1; break;
            case RIGHT: dx = 1; break;
            case UP: dy = -1; break;
            default: dy = 1;
        }
        int fc = p.getTileCol() + dx, fr = p.getTileRow() + dy;
        boolean isHop = false;
        for (int[] h : HOPS) if ((h[0] == fc && h[1] == fr) || (h[2] == fc && h[3] == fr)) isHop = true;
        if (!isHop) return null;
        int lc = fc + dx, lr = fr + dy;
        if (col.isSolidTile(lc, lr)) return null;
        return new int[] {lc, lr};
    }

    private void tryHop(Player p) {
        // [LESSON: DSA | Array]
        // t stores indexed int data in a fixed-length array.
        int[] t = hopTarget(p);
        if (t == null) return;
        hopFx = p.getX();
        hopFy = p.getY();
        hopTx = t[0] * T + T / 2.0;
        hopTy = t[1] * T + T - 6;
        hopT = 0;
        host.sound("hop_land", 0.5);
    }

    // ---- cabinets
    private int cabinetNear(Player p) {
        for (int i = 0; i < CABS.length; i++) {
            if (toppled[i]) continue;
            double cx = CABS[i][0] * T + T / 2.0, cy = CABS[i][1] * T + T / 2.0;
            double bx2 = CABS[i][2] * T + T / 2.0, by2 = CABS[i][3] * T + T / 2.0;
            double py = p.getY() - 20;
            if (Math.min(Math.hypot(p.getX() - cx, py - cy), Math.hypot(p.getX() - bx2, py - by2)) < 5.6 * T) return i;      // very big reach: you can still grab it after running past
        }
        return -1;
    }

    /** A cabinet in reach that you have already passed (you are closer to the exit than it is). */
    private int cabinetFor(Player p) {
        int i = cabinetNear(p);
        if (i < 0) return -1;
        int dp = dExit[Math.max(0, Math.min(dExit.length - 1, p.getTileRow()))][Math.max(0, Math.min(dExit[0].length - 1, p.getTileCol()))];
        int dc = dExit[CABS[i][1]][CABS[i][0]];
        int pc = p.getTileCol(), pr = p.getTileRow();
        boolean inside = (pc == CABS[i][0] && pr == CABS[i][1]) || (pc == CABS[i][2] && pr == CABS[i][3]);   // never seal the tile you stand on
        int db = dExit[CABS[i][3]][CABS[i][2]];
        int near = db >= 0 ? Math.min(dc, db) : dc;
        return !inside && dp >= 0 && dc >= 0 && dp <= near + 1 ? i : -1;     // you are on the exit side of BOTH tiles: it can never wall you in
    }

    /** Never leave the player inside a fallen piece: if the hitbox overlaps a toppled tile, step out to the free tile nearest the exit. */
    private void unstick(Player p) {
        java.awt.geom.Rectangle2D hb = p.getHitbox();
        boolean inside = false;
        for (int i = 0; i < CABS.length && !inside; i++) {
            if (!toppled[i] || smashed[i]) continue;
            for (int k = 0; k < 2; k++) {
                Rectangle r = new Rectangle(CABS[i][k * 2] * T, CABS[i][k * 2 + 1] * T, T, T);
                if (r.intersects(hb)) { inside = true; break; }
            }
        }
        if (!inside) return;
        int pc = p.getTileCol(), pr = p.getTileRow();
        Point best = null;
        int bd = Integer.MAX_VALUE;
        for (int dr = -3; dr <= 3; dr++) for (int dc = -3; dc <= 3; dc++) {
            int c = pc + dc, r = pr + dr;
            if (r < 0 || c < 0 || r >= dExit.length || c >= dExit[0].length || col.isSolidTile(c, r) || dExit[r][c] < 0) continue;
            boolean cab = false;
            for (int i = 0; i < CABS.length; i++) if (toppled[i] && !smashed[i]) for (int k = 0; k < 2; k++) {
                int cc = CABS[i][k * 2], rr = CABS[i][k * 2 + 1];
                if (Math.abs(cc - c) <= 1 && Math.abs(rr - r) <= 1) cab = true;     // keep a tile of clearance
            }
            if (cab) continue;
            int d = (int) (Math.hypot(c * T + T / 2.0 - p.getX(), r * T + T - 6 - p.getY()) * 10) + dExit[r][c];   // the NEAREST free tile: a small nudge, never a jump
            if (d < bd) { bd = d; best = new Point(c, r); }
        }
        if (best != null) p.setPosition(best.x * T + T / 2.0, best.y * T + T - 6);
    }

    /** True once the whole ending (white light, voices) has played. */
    public boolean done() {
        return phase == Phase.DONE;
    }

    private void topple(int i) {
        toppled[i] = true;
        fallT[i] = -0.25;
        dustT[i] = 0;
        col.setSolid(CABS[i][2], CABS[i][3], true);                  // the corridor is shut
        host.sound("cabinet_crash", 1.0);
        double cx = (CABS[i][0] + CABS[i][2]) / 2.0 * T + T / 2.0, cy = (CABS[i][1] + CABS[i][3]) / 2.0 * T + T / 2.0;
        if (Math.hypot(phX - cx, phY - cy) < 5 * T) { phStun = 2.5; host.toast("The cabinet crashes down on the Phantasm!"); }
        else host.toast("The cabinet crashes across the corridor. That should slow it down.");
    }

    // ---- climax
    private double hbT, hbGap0;                                      // the heartbeat that quickens as it closes in

    private void updateClimax(double dt, Player p) {
        double gap = Math.hypot(phX - p.getX(), phY - p.getY());
        if (stage <= 1) {                                            // your heart, from the moment you reach the dead end: faster and louder the closer it gets; it stops when the last words begin
            if (hbGap0 <= 0) { hbGap0 = Math.max(gap, 6 * T); hbT = 0; }
            double k = 1 - Math.max(0, Math.min(1, (gap - 1.5 * T) / (hbGap0 - 1.5 * T)));
            hbT -= dt;
            if (hbT <= 0) { host.sound("heartbeat", 0.4 + 0.6 * k); hbT = 1.15 - 0.72 * k; }
        }
        switch (stage) {
            case 0:
                if (pt > 0.4) { host.say(CLIMAX_1); stage = 1; }
                break;
            case 1:                                                  // it walks up behind you, slowly
                if (gap > 1.5 * T) {
                    double dx = p.getX() - phX, dy = p.getY() - phY, len = Math.max(1, Math.hypot(dx, dy));
                    phX += dx / len * 55 * dt;
                    phY += dy / len * 55 * dt;
                } else if (!host.talking()) { host.say(CLIMAX_2); stage = 2; pt = 0; }
                break;
            case 2:
                if (!host.talking() && pt > 1.0) { stage = 3; pt = 0; }
                break;
            case 3:                                                  // it fades away into the light
                phAlpha = Math.max(0, 1 - pt / 3.0);
                whiteout = Math.min(0.9, pt / 3.4);
                if (pt > 3.4) { phVisible = false; next(Phase.WAKE); whiteout = 0.9; BackGroundMusic.stop(); }
                break;
            default:
        }
    }

    // ------------------------------------------------------------------ prompts
    public String prompt() {
        if (phase != Phase.RUN) return null;
        if (nearHop) return "SPACE - hop over";
        if (nearCab && cabOk) return pushT > 0.02 ? "Keep holding E!" : "HOLD E - heave it over";
        return null;
    }

    // ------------------------------------------------------------------ drawing (map space)
    /** Under the entities: the family at the bedside, cabinets. */
    public void drawBelow(Graphics2D g) {
        if (phase == Phase.NONE) return;
        load();
        for (int i = 0; i < CABS.length; i++) if (!smashed[i]) drawFurniture(g, i);
        if (phase == Phase.RUN && focusCab >= 0 && !toppled[focusCab] && cabOk) drawCue(g, focusCab);
        drawBits(g);
        if (SHOW_FAMILY && (phase == Phase.GOLD || phase == Phase.GLITCH || (phase == Phase.SHATTER && pt < 0.35))) drawFamily(g);
    }

    // ------------------------------------------------------------------ furniture that can be toppled (locker, tray cart, medicine cabinet)
    private static final int FH = 92;                     // standing height in px

    // [LESSON: DSA | Array]
    // imgFurn stores indexed BufferedImage data in a fixed-length array.
    private BufferedImage[] imgFurn = new BufferedImage[3];

    // [LESSON: DSA | Array]
    // dustT stores indexed double data in a fixed-length array.
    private double[] dustT;

    private void drawFurniture(Graphics2D g, int i) {
        BufferedImage im = imgFurn[i % 3];
        int ax = CABS[i][0] * T, ay = CABS[i][1] * T, bx = CABS[i][2] * T, by = CABS[i][3] * T;
        int W = im != null ? Math.round(im.getWidth() * (float) FH / im.getHeight()) : 44;
        double f = toppled[i] ? fallT[i] : -1;
        double cx = ax + T / 2.0, base = ay + T - 2;
Object oldAA = g.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        AffineTransform outer = g.getTransform();
        if (smashIdx == i && smashT > 0) g.translate((rnd.nextDouble() - 0.5) * 5, (rnd.nextDouble() - 0.5) * 3);      // the Phantasm tearing at it
        if (!toppled[i] || f < 0) {                                                  // standing
            double near = (focusCab == i && cabOk) ? 1 : 0;
            float ga = (float) (0.16 + 0.05 * Math.sin(clock * 2 + i) + 0.22 * near);
            java.awt.geom.Point2D.Double gc = new java.awt.geom.Point2D.Double(cx, base - FH / 2.0);
            java.awt.RadialGradientPaint rg = new java.awt.RadialGradientPaint(gc, (float) (FH * 0.85),
                    new float[] { 0f, 1f }, new Color[] { new Color(255, 225, 160, (int) (255 * ga)), new Color(255, 225, 160, 0) });
            java.awt.Paint op = g.getPaint();
            g.setPaint(rg);
            g.fillOval((int) (cx - FH * 0.85), (int) (base - FH / 2.0 - FH * 0.85), (int) (FH * 1.7), (int) (FH * 1.7));
            g.setPaint(op);
double wob = Math.sin(clock * 0.9 + i) * 0.006;                               // idle creak
            double dp = Math.hypot(phX - cx, phY - base), pd = Math.hypot(lastPx - cx, lastPy - base);
            if (phase == Phase.RUN && phVisible) wob += Math.sin(clock * 38 + i * 3) * 0.03 * Math.max(0, 1 - dp / (7 * T));   // rattles as the Phantasm nears
            if (phase == Phase.RUN && pd < 3.3 * T) wob += Math.sin(clock * 9 + i) * 0.012;                                  // nervously rocks when you stand close
if (!toppled[i] && pushIdx == i && pushT > 0.02) {                          // being heaved: leans away, strains and shudders
                int lean = bx > ax ? 1 : bx < ax ? -1 : 0;
                wob += lean * pushT * 0.14 + Math.sin(clock * 48) * 0.025 * pushT;
            }
            if (toppled[i]) wob += Math.sin(clock * 55) * 0.06 * (1 - (-f) / 0.25 * 0.3);
            g.setColor(new Color(0, 0, 0, 80));
            g.fillOval((int) cx - W / 2, (int) base - 6, W, 12);
            java.awt.geom.AffineTransform at = g.getTransform();
            g.translate(cx, base);
            g.rotate(wob);
            if (im != null) g.drawImage(im, -W / 2, -FH, W, FH, null);
            else { g.setColor(new Color(92, 70, 52)); g.fillRect(-W / 2, -FH, W, FH); g.setColor(new Color(40, 30, 22)); g.drawRect(-W / 2, -FH, W, FH); }
            g.setTransform(at);
        } else {
            double p = f < 0.8 ? Math.pow(f / 0.8, 2.0) : 1 - 0.07 * Math.sin((f - 0.8) / 0.2 * Math.PI);   // accelerates, lands, bounces a little
            if (by == ay) {                                                          // falls sideways: rotates about its foot
                int dir = bx > ax ? 1 : -1;
                double pvx = cx - dir * 12, pvy = base + (ay + T / 2.0 - base) * Math.min(1, p);
                g.setColor(new Color(0, 0, 0, (int) (40 + 50 * Math.min(1, p))));
                g.fillOval((int) (Math.min(pvx, pvx + dir * FH * p)), (int) (pvy - W / 2.0 + 6), (int) (FH * Math.min(1, p)) + 6, W - 6);
                java.awt.geom.AffineTransform at = g.getTransform();
                g.translate(pvx, pvy);
                g.rotate(dir * p * Math.PI / 2);
                if (im != null) g.drawImage(im, -W / 2, -FH, W, FH, null);
                else { g.setColor(new Color(70, 52, 38)); g.fillRect(-W / 2, -FH, W, FH); }
                g.setTransform(at);
            } else {                                                                 // falls toward / away from the camera: slides and squashes
                int minY = Math.min(ay, by);
                double y0 = base - FH, h0 = FH, y1 = minY + 5, h1 = 2 * T - 10;
                double dip = 1 - 0.40 * Math.sin(Math.min(1, p) * Math.PI);
                double yy = y0 + (y1 - y0) * Math.min(1, p), hh = (h0 + (h1 - h0) * Math.min(1, p)) * dip;
                double yc = yy + (h0 + (h1 - h0) * Math.min(1, p)) / 2;
                g.setColor(new Color(0, 0, 0, 90));
                g.fillOval((int) cx - W / 2, (int) (minY + T - 6), W, 14);
                if (im != null) g.drawImage(im, (int) cx - W / 2, (int) (yc - hh / 2), W, (int) hh, null);
                else { g.setColor(new Color(70, 52, 38)); g.fillRect((int) cx - W / 2, (int) (yc - hh / 2), W, (int) hh); }
            }
            if (f >= 0.8 && dustT[i] < 0.7) {                                        // dust thrown up where it lands
                double lx = (ax + bx) / 2.0 + T / 2.0, ly = (ay + by) / 2.0 + T / 2.0 + 8;
                double d = dustT[i];
                Composite old = g.getComposite();
                for (int k = 0; k < 9; k++) {
                    double ang = k * 0.7 + i, dist = d * (36 + (k % 3) * 22);
                    g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, (float) Math.max(0, 0.45 * (1 - d / 0.7))));
                    g.setColor(new Color(150, 145, 135));
                    int r = (int) (4 + d * 16);
                    g.fillOval((int) (lx + Math.cos(ang) * dist) - r, (int) (ly + Math.sin(ang) * dist * 0.6 - d * 14) - r, 2 * r, 2 * r);
                }
                g.setComposite(old);
            }
        }
        g.setTransform(outer);
        if (oldAA != null) g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, oldAA);
    }

    // ------------------------------------------------------------------ debris and rattles
    private static final class Bit { double x, y, vx, vy, rot, vr, life, max, size; int kind; Color c; }
    private final List<Bit> bits = new ArrayList<>();

    // [LESSON: DSA | Array]
    // landed stores indexed boolean data in a fixed-length array.
    private boolean[] landed;
    private static final double SCARE_DIST = 5.5 * 50;       // the ghost face fires this far from you (the grab is at 30 px)
    private boolean scareArmed = true, scareFlag;
    /** GamePanel asks once per frame: true exactly once each time the Phantasm closes in. */
    public boolean pollScare() {
        boolean f = scareFlag;
        scareFlag = false;
        return f;
    }
    private double shakeT, pushT;
    private boolean eHeld;
    private int pushIdx = -1;
    private static final double PUSH_TIME = 1.3;      // seconds of holding E to heave it over
    private int focusCab = -1;
    private double lastPx, lastPy;

    /** What flies out when piece i hits the floor (or is smashed): papers from the locker, tools from the tray, glass from the cabinet. */
    private void spill(int i, boolean smash) {
        double lx = (CABS[i][0] + CABS[i][2]) / 2.0 * T + T / 2.0, ly = (CABS[i][1] + CABS[i][3]) / 2.0 * T + T / 2.0;
        int type = i % 3, n = smash ? 22 : 12;
        for (int k = 0; k < n; k++) {
            Bit b = new Bit();
            double ang = rnd.nextDouble() * Math.PI * 2, sp = 40 + rnd.nextDouble() * (smash ? 190 : 120);
            b.x = lx + (rnd.nextDouble() - 0.5) * 30;
            b.y = ly + (rnd.nextDouble() - 0.5) * 16;
            b.vx = Math.cos(ang) * sp;
            b.vy = Math.sin(ang) * sp * 0.55 - 40;
            b.rot = rnd.nextDouble() * 6;
            b.vr = (rnd.nextDouble() - 0.5) * 14;
            b.max = b.life = (smash ? 1.6 : 2.4) + rnd.nextDouble();
            if (smash) { b.kind = 3; b.c = new Color(80 + rnd.nextInt(30), 62 + rnd.nextInt(20), 48); b.size = 4 + rnd.nextDouble() * 8; }
            else if (type == 0) { b.kind = 0; b.c = new Color(205, 200, 185); b.size = 6 + rnd.nextDouble() * 6; }          // loose papers
            else if (type == 1) { b.kind = k % 2 == 0 ? 1 : 3; b.c = k % 2 == 0 ? new Color(170, 175, 180) : new Color(95, 90, 90); b.size = 4 + rnd.nextDouble() * 5; }   // instruments, rust
            else { b.kind = 2; b.c = new Color(160, 195, 205); b.size = 4 + rnd.nextDouble() * 6; }                         // glass shards
            bits.add(b);
        }
    }

    private void updateBits(double dt) {
        if (shakeT > 0) shakeT -= dt;
        for (int k = bits.size() - 1; k >= 0; k--) {
            Bit b = bits.get(k);
            b.life -= dt;
            if (b.life <= 0) { bits.remove(k); continue; }
            b.x += b.vx * dt;
            b.y += b.vy * dt;
            b.rot += b.vr * dt;
            b.vx *= Math.pow(0.18, dt);
            b.vy = b.vy * Math.pow(0.18, dt) + 160 * dt * (b.life > b.max - 0.35 ? 1 : 0.0);
        }
    }

    private void drawBits(Graphics2D g) {
        Composite old = g.getComposite();
        AffineTransform at = g.getTransform();
        for (Bit b : bits) {
            float a = (float) Math.min(1, b.life / 0.6);
            g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, a));
            g.setColor(b.c);
            g.translate(b.x, b.y);
            g.rotate(b.rot);
            int s = (int) b.size;
            if (b.kind == 0) { g.fillRect(-s / 2, -s / 3, s, (int) (s * 0.7)); g.setColor(new Color(90, 85, 80, 160)); g.drawLine(-s / 2 + 1, 0, s / 2 - 1, 0); }
            else if (b.kind == 1) g.fillRect(-s, -1, s * 2, 2);
            else if (b.kind == 2) g.fillPolygon(new int[] { -s / 2, s / 2, 0 }, new int[] { s / 3, s / 3, -s / 2 }, 3);
            else g.fillRect(-s / 2, -s / 3, s, (int) (s * 0.66));
            g.setTransform(at);
        }
        g.setComposite(old);
    }

    /** The "press E" cue over the piece you can topple: a pulsing outline and a bobbing key. */
    private void drawCue(Graphics2D g, int i) {
        int ax = CABS[i][0] * T, ay = CABS[i][1] * T;
        double pulse = 0.5 + 0.5 * Math.sin(clock * 6);
        Composite old = g.getComposite();
        g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, (float) (0.35 + 0.4 * pulse)));
        g.setColor(new Color(255, 215, 120));
        g.setStroke(new BasicStroke(2f));
        g.drawRoundRect(ax - 8, ay + T - FH - 4, T + 16, FH + 6, 10, 10);
        g.setComposite(old);
        int bx = ax + T / 2 - 11, by = (int) (ay + T - FH - 30 + Math.sin(clock * 4) * 3);
        g.setColor(new Color(20, 18, 16, 220));
        g.fillRoundRect(bx, by, 22, 22, 6, 6);
        g.setColor(new Color(255, 215, 120));
        g.drawRoundRect(bx, by, 22, 22, 6, 6);
        g.setFont(GameFonts.ui(15));
        g.drawString("E", bx + 6, by + 17);
        if (pushIdx == i && pushT > 0.02) {                                           // strain meter
            int w = T + 10, x = ax - 5, y = by - 10;
            g.setColor(new Color(0, 0, 0, 190));
            g.fillRoundRect(x, y, w, 8, 6, 6);
            g.setColor(pushT > 0.75 ? new Color(230, 80, 50) : new Color(255, 200, 90));
            g.fillRoundRect(x + 1, y + 1, (int) ((w - 2) * Math.min(1, pushT)), 6, 5, 5);
        }
    }

    private BufferedImage imgFace;
    private boolean faceLoaded;
    /** The ghost face slams over the whole screen when the Phantasm gets you (src/assets/sprites/scary_face.png). */
    private void drawScaryFace(Graphics2D g, int w, int h) {
        if (!faceLoaded) { faceLoaded = true; imgFace = Cabinet.loadSprite("/assets/sprites/scary_face.png"); }
        double t = caughtT - 0.3;
        float a = (float) Math.min(1, t / 0.08);
        Composite old = g.getComposite();
        g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, a));
        g.setColor(new Color(10, 10, 14));
        g.fillRect(0, 0, w, h);
        double zoom = 1.0 + 0.3 * Math.min(1, t / 1.6);
        int dw = (int) (w * zoom), dh = (int) (h * zoom);
        int sx = (int) ((rnd.nextDouble() - 0.5) * 20), sy = (int) ((rnd.nextDouble() - 0.5) * 20);
        if (imgFace != null) g.drawImage(imgFace, (w - dw) / 2 + sx, (h - dh) / 2 + sy, dw, dh, null);
        else { g.setColor(new Color(220, 225, 235)); g.fillOval(w / 2 - 120, h / 2 - 160, 240, 320); }
        g.setComposite(old);
    }

    private void drawFamily(Graphics2D g) {
        // [LESSON: DSA | 2D array]
        // fam stores indexed double data in nested arrays.
        double[][] fam = {MOM, DAD};

        // [LESSON: DSA | Array]
        // nice stores indexed BufferedImage data in a fixed-length array.
        BufferedImage[] nice = {imgMom, imgDad}, creepy = {imgMomC, imgDadC};
        for (int i = 0; i < 2; i++) {
            boolean glitch = phase != Phase.GOLD;
            // in the glitch phase the smiles flicker between the loving face and the wrong one (the wrong one wins more and more)
            boolean wrong = glitch && (phase == Phase.SHATTER || rnd.nextDouble() < 0.35 + pt * 0.15);
            BufferedImage im = wrong && creepy[i] != null ? creepy[i] : nice[i];
            if (im == null) continue;
            int x = (int) (fam[i][0] * T) - im.getWidth() / 2, y = (int) (fam[i][1] * T) - im.getHeight();
            double sway = phase == Phase.GOLD ? Math.sin(clock * 1.2 + i) * 1.0 : 0;       // after the glitch they stop moving entirely
            g.drawImage(im, x + (int) sway, y, null);
            if (glitch) {                                                                   // static tearing across them
                for (int k = 0; k < 7; k++) {
                    int yy = y + rnd.nextInt(im.getHeight()), off = rnd.nextInt(14) - 7;
                    g.setColor(new Color(220, 230, 220, 110));
                    g.fillRect(x + off, yy, im.getWidth(), 1 + rnd.nextInt(2));
                }
            }
        }
    }

    /** Over the entities: the Phantasm, wrapped in static and fractured light. */
    public void drawAbove(Graphics2D g) {
        if (!phVisible || phase == Phase.NONE) return;
        load();
        // movement direction (for the walk row of phantasm.png)
        double mdx = phX - lastPhX, mdy = phY - lastPhY;
        if (Math.hypot(mdx, mdy) > 0.15) {
            if (Math.abs(mdx) >= Math.abs(mdy)) face = mdx < 0 ? 2 : 3; else face = mdy < 0 ? 0 : 1;   // 0 up, 1 down, 2 left, 3 right
        }
        lastPhX = phX;
        lastPhY = phY;
        boolean atk = phase == Phase.CAUGHT && imgAttack != null;
        BufferedImage sheet = atk ? imgAttack : imgPhantasm;
        float a = (float) Math.max(0, Math.min(1, phAlpha)) * (phStun > 0 ? 0.55f : 1f);
        int px = (int) phX, py = (int) phY;
        if (sheet == null) {                                        // sprite missing: a plain dark figure so it is never invisible
            g.setColor(new Color(0, 0, 0, 110));
            g.fillOval(px - 22, py - 8, 44, 14);
            g.setColor(new Color(15, 12, 16));
            g.fillRoundRect(px - 18, py - 92, 36, 90, 16, 16);
            g.setColor(new Color(230, 40, 40));
            g.fillOval(px - 10, py - 76, 6, 6);
            g.fillOval(px + 4, py - 76, 6, 6);
            return;
        }
        int sx0, sy0, sw, sh;
        boolean flip = face == 2;
        if (atk) {                                                  // phantasm_attack.png: 9 frames of 192x128, facing right
            int fr = Math.min(8, (int) (caughtT / 0.07));
            sw = 192;
            sh = 128;
            sx0 = fr * 192;
            sy0 = 0;
            flip = face == 2;
        } else {
            sw = 128;
            sh = 128;
            int step = (int) (clock * 6) % 2;
            if (face == 0) { sx0 = 0; sy0 = 128; }                  // row 1: back view
            else if (face == 1) { sx0 = 0; sy0 = 256; }             // row 2: front view
            else { sx0 = step * 128; sy0 = 0; }                     // row 0: walk right (mirrored for left)
        }
        double sc = phase == Phase.CAUGHT ? 0.9 + 1.6 * Math.min(1, caughtT / 0.6) : 0.9;     // it rushes at you
        int dw = (int) (sw * sc), dh = (int) (sh * sc);
        int x = px - dw / 2, y = py - dh + 10;
        Composite old = g.getComposite();
        g.setColor(new Color(0, 0, 0, (int) (90 * a)));
        g.fillOval(x + dw / 6, py - 10, dw * 2 / 3, 16);                                   // shadow
        for (int k = 0; k < 3; k++) {                                                     // fractured copies
            int ox = k == 0 ? 0 : (int) ((rnd.nextDouble() - 0.5) * 16), oy = k == 0 ? 0 : (int) ((rnd.nextDouble() - 0.5) * 6);
            g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, k == 0 ? a : a * 0.28f));
            if (flip) g.drawImage(sheet, x + ox, y + oy, x + ox + dw, y + oy + dh, sx0 + sw, sy0, sx0, sy0 + sh, null);
            else g.drawImage(sheet, x + ox, y + oy, x + ox + dw, y + oy + dh, sx0, sy0, sx0 + sw, sy0 + sh, null);
        }
        g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, a * 0.5f));
        for (int k = 0; k < 6; k++) {                                                     // static
            g.setColor(new Color(200, 210, 205, 120));
            g.fillRect(x - 4 + rnd.nextInt(dw + 8), y + rnd.nextInt(dh), 6 + rnd.nextInt(18), 1);
        }
        g.setComposite(old);
    }

    /** A glowing arrow beside the player that points along the route to the dead end (screen space). */
    public void drawPointer(Graphics2D g, double camX, double camY, double zoom) {
        if (phase != Phase.RUN || route.size() < 3) return;
        Point tgt = route.get(Math.min(route.size() - 1, 6));
        double tx = tgt.x * T + T / 2.0, ty = tgt.y * T + T / 2.0;
        double sx = (playerX - camX) * zoom, sy = (playerY - 30 - camY) * zoom;
        double ang = Math.atan2(ty - (playerY - 20), tx - playerX);
        double bob = Math.sin(clock * 6) * 4;
        AffineTransform keep = g.getTransform();
        Object aa = g.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.translate(sx + Math.cos(ang) * (62 + bob), sy + Math.sin(ang) * (62 + bob));
        g.rotate(ang);
        Path2D.Double arrow = new Path2D.Double();
        arrow.moveTo(14, 0);
        arrow.lineTo(-8, -10);
        arrow.lineTo(-3, 0);
        arrow.lineTo(-8, 10);
        arrow.closePath();
        g.setColor(new Color(120, 255, 170, 70));
        g.fill(new java.awt.geom.AffineTransform(1.7, 0, 0, 1.7, 0, 0).createTransformedShape(arrow));
        g.setColor(new Color(150, 255, 190, 200));
        g.fill(arrow);
        g.setTransform(keep);
        if (aa != null) g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, aa);
    }

    // ------------------------------------------------------------------ screen overlay
    /** The run is dark: a dim layer, heavy corners, and a little drifting fog. */
    private BufferedImage vig;

    private void drawDarkFog(Graphics2D g, int w, int h) {
        g.setColor(new Color(0, 4, 10, 60));
        g.fillRect(0, 0, w, h);
        if (vig == null) {                                                    // built once, in software: no per-frame gradient paint
            int vw = 200, vh = 130;
            vig = new BufferedImage(vw, vh, BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < vh; y++) for (int x = 0; x < vw; x++) {
                double d = Math.hypot((x - vw / 2.0) / (vw / 2.0), (y - vh / 2.0) / (vh / 2.0)) / 1.2;
                double a = d < 0.55 ? 0 : Math.min(1, (d - 0.55) / 0.45);
                vig.setRGB(x, y, ((int) (215 * a * a) << 24));
            }
        }
        Object ip = g.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(vig, 0, 0, w, h, null);
        if (ip != null) g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, ip);
        SmokeOverlay.draw(g, w, h, 0.20f);
    }

    public void drawOverlay(Graphics2D g, int w, int h) {
        if (phase == Phase.NONE) return;
        if (phase == Phase.CAUGHT && caughtT > 0.3) drawScaryFace(g, w, h);
        Composite old = g.getComposite();
        Object aa = g.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        if (phase == Phase.RUN || phase == Phase.CAUGHT) drawDarkFog(g, w, h);
        switch (phase) {
            case GOLD: {                                              // oversaturated, dreamlike golden hour
                g.setColor(new Color(255, 190, 90, (int) (62 + 12 * Math.sin(clock * 1.5))));
                g.fillRect(0, 0, w, h);
                g.setColor(new Color(255, 245, 210, 38));
                g.fillOval(-w / 4, -h / 3, w + w / 2, h + h / 3);
                break;
            }
            case GLITCH: {
                boolean sick = rnd.nextDouble() < 0.4 + pt * 0.12;
                g.setColor(sick ? new Color(80, 130, 100, 110) : new Color(255, 190, 90, 70));
                g.fillRect(0, 0, w, h);
                for (int k = 0; k < 24; k++) {                         // static
                    g.setColor(new Color(220, 230, 220, 40 + rnd.nextInt(60)));
                    g.fillRect(rnd.nextInt(w), rnd.nextInt(h), 20 + rnd.nextInt(180), 1 + rnd.nextInt(3));
                }
                for (int k = 0; k < 9; k++) {                          // the walls bleed
                    int x = (int) ((k * 131 + 40) % w), len = (int) Math.min(h * 0.5, pt * 70 + 20 + (k * 37) % 60);
                    g.setColor(new Color(120, 14, 12, 150));
                    g.fillRect(x, 0, 5, len);
                    g.fillOval(x - 2, len - 3, 9, 9);
                }
                break;
            }
            case SHATTER:
                break;
            default: {                                                  // the decayed hospital: sick green-grey with failing fluorescents
                double flick = rnd.nextDouble() < 0.025 ? 0.5 : 0;
                g.setColor(new Color(60, 100, 82, (int) (46 + 130 * flick)));
                g.fillRect(0, 0, w, h);
                if (phase == Phase.RUN || phase == Phase.CAUGHT) {
                    double gap = Math.hypot(phX - playerX, phY - playerY);
                    double threat = Math.max(0, Math.min(1, 1 - gap / (12.0 * T)));
                    if (threat > 0.02) {
                        int a = (int) (threat * 120 * (0.8 + 0.2 * Math.sin(clock * (6 + 10 * threat))));
                        for (int k = 0; k < 6; k++) {
                            g.setColor(new Color(150, 0, 0, Math.max(0, a / 6)));
                            int in = k * 26;
                            g.setStroke(new BasicStroke(26));
                            g.drawRect(in - 13, in - 13, w - 2 * in + 26, h - 2 * in + 26);
                        }
                    }
                }
            }
        }
        if (flash > 0) {
            g.setColor(new Color(255, 255, 255, (int) (255 * Math.min(1, flash))));
            g.fillRect(0, 0, w, h);
        }
        if (whiteout > 0) {
            g.setColor(new Color(255, 252, 240, (int) (255 * Math.min(1, whiteout))));
            g.fillRect(0, 0, w, h);
        }
        if (phase == Phase.RUN) drawTimer(g, w);
        g.setComposite(old);
        if (aa != null) g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, aa);
    }

    private void drawTimer(Graphics2D g, int w) {
        double t = Math.max(0, timer);
        int m = (int) (t / 60), s = (int) (t % 60), cs = (int) ((t * 100) % 100);
        String txt = String.format("%02d:%02d.%02d", m, s, cs);
        boolean low = t < 10;
        boolean blink = low && ((int) (clock * 4) % 2 == 0);
        g.setFont(GameFonts.ui(30));
        int tw = g.getFontMetrics().stringWidth(txt);
        g.setColor(new Color(0, 0, 0, 150));
        g.fillRoundRect(w / 2 - tw / 2 - 16, 56, tw + 32, 46, 12, 12);
        g.setColor(low ? (blink ? new Color(255, 60, 40) : new Color(160, 20, 16)) : new Color(220, 235, 225));
        g.drawString(txt, w / 2 - tw / 2, 90);
        int bw = tw + 32, bx = w / 2 - bw / 2;
        g.setColor(new Color(0, 0, 0, 150));
        g.fillRect(bx, 104, bw, 5);
        g.setColor(low ? new Color(220, 40, 30) : new Color(120, 200, 160));
        g.fillRect(bx, 104, (int) (bw * (t / timerMax)), 5);
    }
}
