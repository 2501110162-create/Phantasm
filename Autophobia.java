package filecode;

import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Composite;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.Random;

/**
 * AUTOPHOBIA - the fear of being alone. A pure jumpscare: it never hunts, never touches you and deals NO damage.
 * It is not a Monster at all (no AI, no collision, no hit), just a picture that appears exactly on the player,
 * fills the screen with its face for about a second together with a scream and a screen shake, then vanishes.
 *
 * Spawn checks (all rare, and all share one long cooldown so it stays unpredictable):
 *  - the flashlight is switched ON after at least DARK_BEFORE_LIGHT seconds in the dark       -> P_FLASH
 *  - sprinting through the dark (flashlight off), a check every SPRINT_STEP seconds of running -> P_SPRINT
 *  - a rare background timer (AMBUSH_MIN..AMBUSH_MAX seconds) that fires in a quiet moment      -> P_AMBUSH
 * GamePanel calls update() every frame while playing, draw() in the world (under the overlay) and drawOverlay() on screen.
 *
 * Audio: assets/audio/autophobia_scream.wav is the original scream with its silent lead-in and slow swell cut off, starting
 * on a loud frame with an 8 ms fade-in, so the sound lands on the very frame the face flashes (see SOUND_LEAD below).
 */
public final class Autophobia {
    // ---------------------------------------------------------------- knobs
    // [LESSON: OOP 1 | Encapsulation]
    // Private state; related fields are managed within this class.
    private static final double P_FLASH = 0.25, P_SPRINT = 0.15, P_AMBUSH = 0.80;
    private static final double P_LOOK = 0.22, P_STILL = 0.30, P_LINGER = 0.20;
    private static final double STILL_AFTER = 14, LINGER_AFTER = 12, LOOK_TIME = 0.5;
    private static final double DARK_BEFORE_LIGHT = 4.0;       // seconds without the flashlight before switching it on counts
    private static final double SPRINT_STEP = 3.0;             // seconds of sprinting in the dark per check
    private static final double AMBUSH_MIN = 70, AMBUSH_MAX = 170;
    private static final double START_GRACE = 45;              // nothing happens in the first minute and a half of a game
    private static final double CHECK_COOLDOWN = 25;           // after ANY check (hit or miss) no other check for this long
    private static final double SPAWN_MIN = 120, SPAWN_MAX = 260;     // after it really appears: a long and different silence every time
    private static final double SHAKE_PIXELS = 18;
    /** Seconds to hold the face back so the sound (whose output buffer starts a little late) and the picture land together. 0 = both at once. */
    private static final double SOUND_LEAD = 0.0;
    private static final String SCREAM = "autophobia_scream";

    /** What happens this time. Not every appearance is the same, so it can not be learned. */
    public enum Variant { SCREAM, GLIMPSE, WHISPER, DRAIN_BATTERY, DRAIN_STAMINA, GIFT }
    private Variant variant = Variant.SCREAM, pendingEffect;
    private double dur = 1.0;                                  // length of the current appearance
    private double stillT, lingerT, lookT;
    private final Random rnd = new Random();
    private BufferedImage face, jump, attack;      // face = autophobia_scare.png (the real one); the other two are fallbacks
    private boolean loaded;

    private double cooldown = START_GRACE, ambushT, darkT, sprintT;
    private boolean prevLight;
    private double lx = Double.NaN, ly;
    private double t = -1;                                      // seconds since it appeared (< 0 = not here)
    private double pendingSound = -1;

    public Autophobia() {
        reset();
    }

    public void reset() {
        t = -1;
        pendingSound = -1;
        stillT = lingerT = lookT = 0;
        pendingEffect = null;
        cooldown = START_GRACE;
        ambushT = AMBUSH_MIN + rnd.nextDouble() * (AMBUSH_MAX - AMBUSH_MIN);
        darkT = 0;
        sprintT = 0;
        prevLight = false;
        lx = Double.NaN;
    }

    public static void preload() {
        Sound.preload(SCREAM);
    }

    public boolean active() {
        return t >= 0;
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
    private double shakeStrength() {
        return t < 0 || variant == Variant.WHISPER || variant == Variant.GIFT ? 0 : Math.max(0, 1 - t / dur);
    }

    /**
     * @param feetX,feetY the player's position
     * @param flashOn     flashlight on right now
     * @param running     the run key is held
     * @param quiet       nothing is hunting the player and no dialogue is on screen (safe moment for a random ambush)
     * @param allowed     false in cut-scenes, chases, menus, puzzles: no checks at all and the timers wait
     */
    /** Returns the effect GamePanel must apply (battery / stamina cost, gift) once per appearance, then null. */
    public Variant pollEffect() {
        Variant v = pendingEffect;
        pendingEffect = null;
        return v;
    }

    /** Call each frame with the aim angle (radians) and the movement direction: catches the player looking back while walking. */
    public void observe(double dt, double aim, double mvx, double mvy, boolean allowed) {
        if (!allowed || t >= 0 || (mvx == 0 && mvy == 0)) { lookT = Math.max(0, lookT - dt); return; }
        double diff = Math.abs(Math.IEEEremainder(Math.atan2(mvy, mvx) - aim, 2 * Math.PI));
        if (diff > 2.4) { lookT += dt; if (lookT >= LOOK_TIME) { lookT = -3; check(P_LOOK, 0, 0); } }   // walking one way, aiming the other
        else lookT = Math.max(0, lookT - dt);
    }

    public void update(double dt, double feetX, double feetY, boolean flashOn, boolean running, boolean quiet, boolean allowed) {
        if (t >= 0) {                                            // it is here: play out, then vanish
            if (pendingSound >= 0) { pendingSound -= dt; if (pendingSound <= 0) { Sound.play(SCREAM, 1.0); pendingSound = -1; } }
            t += dt;
            if (t >= dur) { t = -1; }                       // despawned: gone from the map
            return;
        }
        double moved = Double.isNaN(lx) ? 0 : Math.hypot(feetX - lx, feetY - ly);
        lx = feetX;
        ly = feetY;
        if (!allowed) { prevLight = flashOn; return; }
        if (cooldown > 0) cooldown -= dt;
        boolean moving = dt > 0 && moved / dt > 25 && moved / dt < 2000;
        // 0) standing still too long, or lingering in the dark
        if (!moving) { stillT += dt; if (stillT >= STILL_AFTER) { stillT = 0; check(P_STILL, feetX, feetY); } } else stillT = 0;
        if (!flashOn) { lingerT += dt; if (lingerT >= LINGER_AFTER) { lingerT = 0; check(P_LINGER, feetX, feetY); } } else lingerT = 0;

        // 1) flashlight switched on after a while in the dark
        if (!flashOn) darkT += dt;
        if (flashOn && !prevLight) {
            if (darkT >= DARK_BEFORE_LIGHT) check(P_FLASH, feetX, feetY);
            darkT = 0;
        }
        if (flashOn) darkT = 0;
        prevLight = flashOn;

        // 2) running through the dark
        if (!flashOn && running && moving) {
            sprintT += dt;
            if (sprintT >= SPRINT_STEP) { sprintT = 0; check(P_SPRINT, feetX, feetY); }
        } else sprintT = Math.max(0, sprintT - dt);

        // 3) rare random ambush in a quiet moment
        ambushT -= dt;
        if (ambushT <= 0) {
            if (quiet) {
                check(P_AMBUSH, feetX, feetY);
                ambushT = AMBUSH_MIN + rnd.nextDouble() * (AMBUSH_MAX - AMBUSH_MIN);
            } else ambushT = 5;                                  // not a quiet moment: look again in a few seconds
        }
    }

    private void check(double chance, double feetX, double feetY) {
        if (cooldown > 0 || t >= 0) return;                      // anti-spam: one check per cooldown window
        cooldown = CHECK_COOLDOWN;
        if (rnd.nextDouble() < chance) spawn(feetX, feetY);               // a random variant (see pickVariant)
    }

    /** Debug / scripted use: appears right now. */
    public void spawn(double feetX, double feetY) {
        spawn(feetX, feetY, pickVariant());
    }

    /** Mostly the scream, but also glimpses, whispers that lead to nothing, costly screams and (rarely) a kind one. */
    private Variant pickVariant() {
        double r = rnd.nextDouble();
        if (r < 0.34) return Variant.SCREAM;
        if (r < 0.50) return Variant.GLIMPSE;
        if (r < 0.72) return Variant.WHISPER;          // a fake-out: no jumpscare at all
        if (r < 0.84) return Variant.DRAIN_BATTERY;
        if (r < 0.95) return Variant.DRAIN_STAMINA;
        return Variant.GIFT;                           // rare: it helps you
    }

    public void spawn(double feetX, double feetY, Variant v) {
        t = 0;
        variant = v;
        pendingEffect = v;
        dur = v == Variant.GLIMPSE ? 0.5 : v == Variant.WHISPER ? 2.4 : v == Variant.GIFT ? 2.2 : 1.0;
        boolean quiet = v == Variant.WHISPER || v == Variant.GIFT;
        cooldown = quiet ? 90 : SPAWN_MIN + rnd.nextDouble() * (SPAWN_MAX - SPAWN_MIN);
        if (v == Variant.WHISPER) AtmoSound.play("atmo_whisper", 1.0, rnd.nextDouble() * 1.6 - 0.8, 0.0);
        else if (v == Variant.GIFT) AtmoSound.play("atmo_whisper", 0.6, 0, 0.5);
        else if (v == Variant.GLIMPSE) Sound.play(SCREAM, 0.35);
        else if (SOUND_LEAD <= 0) Sound.play(SCREAM, 1.0); else pendingSound = SOUND_LEAD;
        System.out.println("[Autophobia] appears: " + v);
    }

    private void load() {
        if (loaded) return;
        loaded = true;
        face = Cabinet.loadSprite("/assets/sprites/autophobia_scare.png");  // the Autophobia face, full screen
        if (face == null) jump = Cabinet.loadSprite("/assets/sprites/autophobia_jump.png");   // old fallback: 3 lunge frames side by side
        if (face == null && jump == null) {                                                  // not copied yet: use the Phantasm attack strip you already have
            attack = Cabinet.loadSprite("/assets/sprites/phantasm_attack.png");
            System.err.println("[Autophobia] autophobia_jump.png missing in src/assets/sprites/ (using phantasm_attack.png instead)");
        }
    }

    /** Nothing is drawn on the map: the Phantasm only exists as the full-screen lunge (see drawOverlay), then it is gone. */
    public void draw(Graphics2D g) {
    }

    /** Fake-out and gift: no face. The light stutters and the screen breathes; for the gift it turns pale and warm instead of red. */
    private void drawQuiet(Graphics2D g, int w, int h) {
        double k = Math.sin(Math.PI * Math.min(1, t / dur));                 // fades in and out
        boolean gift = variant == Variant.GIFT;
        double flick = gift ? 0.5 + 0.5 * Math.sin(t * 6) : (rnd.nextDouble() < 0.35 ? 1 : 0.35);
        g.setColor(gift ? new Color(255, 235, 190, (int) (60 * k * flick)) : new Color(0, 0, 0, (int) (150 * k * flick)));
        g.fillRect(0, 0, w, h);
        if (!gift) {
            g.setColor(new Color(120, 0, 0, (int) (45 * k * (0.5 + 0.5 * Math.sin(t * 9)))));
            g.fillRect(0, 0, w, h);
        }
    }

    /** The Phantasm's lunge frames blown up over the whole screen (screen space, drawn above the HUD). */
    public void drawOverlay(Graphics2D g, int w, int h) {
        if (t < 0) return;
        load();
        if (variant == Variant.WHISPER || variant == Variant.GIFT) { drawQuiet(g, w, h); return; }
        double a = t < 0.6 * dur ? 1.0 : Math.max(0, 1 - (t - 0.6 * dur) / (0.4 * dur));
        Composite old = g.getComposite();
        Object interp = g.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
        g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, (float) Math.max(0, Math.min(1, a))));
        g.setColor(Color.BLACK);
        g.fillRect(0, 0, w, h);                                              // covers the entire screen, HUD included
        if (face != null) {                                                   // the Autophobia picture, filling the whole screen
            double zoom = 1.0 + 0.22 * Math.min(1, t / dur);             // it creeps closer
            double sc = Math.max(w / (double) face.getWidth(), h / (double) face.getHeight()) * 1.12 * zoom;
            int dw = (int) (face.getWidth() * sc), dh = (int) (face.getHeight() * sc);
            int ox = (w - dw) / 2 + (int) (rnd.nextGaussian() * 5 + shakeX() * 0.8);
            int oy = (h - dh) / 2 + (int) (rnd.nextGaussian() * 5 + shakeY() * 0.8);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(face, ox, oy, dw, dh, null);
            g.setColor(new Color(150, 0, 0, (int) (55 * (0.5 + 0.5 * Math.sin(t * 50)))));      // red pulse
            g.fillRect(0, 0, w, h);
            if (rnd.nextDouble() < 0.18) { g.setColor(new Color(0, 0, 0, 150)); g.fillRect(0, 0, w, h); }   // flicker
        }
        if (face == null && jump == null && attack != null) {                                // fallback: 9 frames of 192x128 facing right, shown big and dark
            int fw = attack.getWidth() / 9, fh = attack.getHeight();
            int f = Math.min(8, (int) (t / 0.07));
            double sc = (h / (double) fh) * 1.1 * (1.0 + 0.3 * Math.min(1, t / dur));
            int dw = (int) (fw * sc), dh = (int) (fh * sc);
            int ox = (w - dw) / 2 + (int) (rnd.nextGaussian() * 6), oy = (h - dh) / 2 + (int) (rnd.nextGaussian() * 6);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            g.drawImage(attack, ox, oy, ox + dw, oy + dh, f * fw, 0, (f + 1) * fw, fh, null);
            g.setColor(new Color(150, 0, 0, (int) (70 * (0.5 + 0.5 * Math.sin(t * 50)))));
            g.fillRect(0, 0, w, h);
        }
        if (face == null && jump != null) {
            int fw = jump.getWidth() / 3, fh = jump.getHeight();
            int f = t < 0.10 ? 0 : t < 0.22 ? 1 : 2;                         // claws up, lunge, arms wide
            double zoom = 1.0 + 0.30 * Math.min(1, t / dur);            // it keeps coming closer
            double sc = (w / (double) fw) * 1.25 * zoom;                     // wider than the screen: always fills it, even while shaking
            int dw = (int) (fw * sc), dh = (int) (fh * sc);
            int ox = (w - dw) / 2 + (int) (rnd.nextGaussian() * 6 + shakeX() * 0.8);
            int oy = (int) (h / 2.0 - 0.27 * dh) + (int) (rnd.nextGaussian() * 6 + shakeY() * 0.8);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            g.drawImage(jump, ox, oy, ox + dw, oy + dh, f * fw, 0, (f + 1) * fw, fh, null);
            // vignette + a red pulse + sanity flicker
            g.setColor(new Color(150, 0, 0, (int) (70 * (0.5 + 0.5 * Math.sin(t * 50)))));
            g.fillRect(0, 0, w, h);
            if (rnd.nextDouble() < 0.15) { g.setColor(new Color(0, 0, 0, 170)); g.fillRect(0, 0, w, h); }
        }
        if (t < 0.05) {                                                      // a white flash on the very first frames
            g.setComposite(old);
            g.setColor(new Color(255, 255, 255, (int) (230 * (1 - t / 0.05))));
            g.fillRect(0, 0, w, h);
            g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, (float) Math.max(0, Math.min(1, a))));
        }
        g.setComposite(old);
        if (interp != null) g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, interp);
    }
}
