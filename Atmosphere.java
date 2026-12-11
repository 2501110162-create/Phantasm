package filecode;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Point2D;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Darkwood-style mood for the manor maps (not the hospital, which has its own look):
 *
 *  - COLOUR GRADE: the whole picture sinks toward a cold, desaturated blue-green; only the pools of light (you, the
 *    flashlight, the lamps) stay warm.
 *  - FOG + DUST: a slow low fog, and motes of dust floating in the flashlight beam.
 *  - SOUND: far-off doors, knocks, steps and whispers from a random direction; a heartbeat that quickens as the Phantasm
 *    closes in; the music drops away just before it reaches you.
 *  - LIGHTS: lamps flicker as the Phantasm comes near and go out when it is close.
 *  - EDGE TRICKS: a pair of eyes or a figure at the very edge of the screen for a moment; the screen edge darkens, pulses
 *    and shakes when you are badly hurt.
 *  - CLUTTER: blood, claw marks, loose papers and overturned furniture strewn over the floors.
 *
 * GamePanel calls update() once per frame, drawDecals() in world space, drawGrade() / drawFogAndDust() / drawEdge() in screen space.
 */
public final class Atmosphere {

    // ------------------------------------------------------------------ knobs
    // [LESSON: OOP 1 | Encapsulation]
    // Private state; related fields are managed within this class.
    private static final int T = GameMap.TILE;
    private static final Color GRADE = new Color(10, 28, 34);              // the cold tint laid over everything
    private static final int GRADE_BASE = 78, GRADE_EDGE = 150;            // alpha next to you / far from any light
    private static final Color WARM = new Color(255, 190, 120);            // light stays warm
    private static final float FOG_STRENGTH = 0.16f;
    private static final float MUSIC_NORMAL = 0.6f;                        // BackGroundMusic volume the game normally uses
    private static final double FAR_SOUND_MIN = 22, FAR_SOUND_MAX = 55;    // seconds between far-off sounds
    private static final double EDGE_EVENT_MIN = 35, EDGE_EVENT_MAX = 85;  // seconds between eyes / figure at the screen edge

    // [LESSON: DSA | Array]
    // FAR_SOUNDS stores indexed String data in a fixed-length array.
    private static final String[] FAR_SOUNDS = { "atmo_door_far", "atmo_creak", "atmo_knock", "atmo_steps", "atmo_whisper", "atmo_creak" };

    private final Random rnd = new Random();
    private double clock;

    // ------------------------------------------------------------------ state shared by update() and the draw calls
    private double heart;                  // 0..1: how close the Phantasm feels (threat and distance)
    private double hpFrac = 1;             // health 0..1
    private double beatT;                  // countdown to the next heartbeat
    private double farT = 30;              // countdown to the next far-off sound
    private double edgeT = 50;             // countdown to the next edge event
    private float music = MUSIC_NORMAL;
    private boolean musicTouched;

    // [LESSON: DSA | ArrayList]
    // Resizable, ordered list.
    private List<double[]> monstersNear = new ArrayList<>();   // {x, y} of monsters that are hunting

    // ------------------------------------------------------------------ performance
    private boolean lite;                  // true: skip fog, dust and lamp pools (switches on by itself when frames get slow)
    private double frameEma = 16, slowFor, fastFor;
    public boolean isLite() {
        return lite;
    }
    /** The heart system decides how hurt you are (1 heart of 3 = the low-health tremble and vignette). */
    public void overrideHp(double fraction) {
        hpFrac = fraction;
    }
    public void setLite(boolean v) {
        lite = v;
    }

    /** Call once per painted frame with the time since the previous one (ms). Slow for ~1.5 s in a row = go light. */
    public void perf(double frameMs) {
        frameEma += (Math.min(frameMs, 100) - frameEma) * 0.08;
        if (lite) {                                                        // it comes back by itself once the game runs fast again
            fastFor = frameEma < 20 ? fastFor + frameMs / 1000.0 : 0;
            if (fastFor > 4) { lite = false; slowFor = 0; fastFor = 0; }
            return;
        }
        slowFor = frameEma > 34 ? slowFor + frameMs / 1000.0 : Math.max(0, slowFor - frameMs / 1000.0);
        if (slowFor > 1.5) { lite = true; System.out.println("[Atmosphere] frames are slow (" + (int) frameEma + " ms): fog, dust and lamp glows switched off"); }
    }

    // ------------------------------------------------------------------ cached gradient images (drawing a gradient per frame is slow)
    private java.awt.image.BufferedImage gradeImg, hurtImg;

    // [LESSON: DSA | HashMap]
    // Hash-based key/value lookup.
    private final Map<Integer, java.awt.image.BufferedImage> glowImgs = new HashMap<>();

    private static java.awt.image.BufferedImage radial(int size, Color inner, Color outer, float innerStop) {
        java.awt.image.BufferedImage im = new java.awt.image.BufferedImage(size, size, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = im.createGraphics();
        g.setPaint(new RadialGradientPaint(new Point2D.Double(size / 2.0, size / 2.0), size / 2f, new float[] { innerStop, 1f }, new Color[] { inner, outer }));
        g.fillRect(0, 0, size, size);
        g.dispose();
        return im;
    }

    /** Draws a cached radial image centred on (x, y) with the given radius and opacity (0..1). */
    private static void blit(Graphics2D g, java.awt.image.BufferedImage im, double x, double y, double r, float alpha) {
        if (alpha <= 0.003f) return;
        g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, Math.min(1f, alpha)));
        g.drawImage(im, (int) (x - r), (int) (y - r), (int) (2 * r), (int) (2 * r), null);
    }

    public void reset() {
        heart = 0;
        beatT = 1;
        farT = 25 + rnd.nextDouble() * 20;
        edgeT = 40 + rnd.nextDouble() * 30;
        edge = null;
        restoreMusic();
    }

    // ------------------------------------------------------------------ update
    /** @param threat GamePanel's 0..1 threat value; @param quiet true during cutscenes / wake-up (no scares then) */
    public void update(double dt, int floor, GameMap map, Player p, double threat, boolean quiet) {
        clock += dt;
        if (!p.isAlive()) { restoreMusic(); return; }
        hpFrac = Math.max(0, Math.min(1, p.getHealth() / (double) Math.max(1, p.getMaxHealth())));

        // how close is the Phantasm?
        double near = 1e9;
        monstersNear.clear();
        for (Monster m : map.getMonsters()) {
            if (!m.isAlive()) continue;
            double d = Math.hypot(m.getX() - p.getX(), m.getY() - p.getY());
            if (!m.isStunned() && m.getThreat() > 0.2) { near = Math.min(near, d); monstersNear.add(new double[] { m.getX(), m.getY() }); }
        }
        double proximity = Math.max(0, Math.min(1, 1 - near / (11.0 * T)));
        double target = Math.max(threat * 0.9, proximity);
        heart += (target - heart) * Math.min(1, dt * 2.5);

        // heartbeat: quickens and gets louder as it nears
        if (!quiet && heart > 0.15) {
            beatT -= dt;
            if (beatT <= 0) {
                beatT = 1.15 - 0.7 * heart;
                AtmoSound.play("atmo_heartbeat", 0.25 + 0.65 * heart, 0, 0);
            }
        } else beatT = Math.min(beatT, 0.4);

        // the quiet before it reaches you: the music drops away, then comes back once it is over
        double wantMusic = heart > 0.35 ? MUSIC_NORMAL * Math.max(0, 1 - (heart - 0.35) / 0.3) : MUSIC_NORMAL;
        float step = (float) (dt * (wantMusic < music ? 1.2 : 0.25));
        float nm = music < wantMusic ? Math.min(wantMusic > 0 ? (float) wantMusic : 0, music + step) : Math.max((float) wantMusic, music - step);
        if (Math.abs(nm - music) > 0.01f) { music = nm; musicTouched = true; BackGroundMusic.setVolume(music); }

        // far-off sounds from a random direction (never while it is hunting you)
        if (!quiet && heart < 0.2) {
            farT -= dt;
            if (farT <= 0) {
                farT = FAR_SOUND_MIN + rnd.nextDouble() * (FAR_SOUND_MAX - FAR_SOUND_MIN);
                String s = FAR_SOUNDS[rnd.nextInt(FAR_SOUNDS.length)];
                double pan = (rnd.nextDouble() * 2 - 1) * 0.95;
                AtmoSound.play(s, 0.30 + rnd.nextDouble() * 0.30, pan, 0.45 + rnd.nextDouble() * 0.3);
            }
        }

        // eyes / a figure at the edge of the screen
        edgeT -= dt;
        if (edge != null) { edge.age += dt; if (edge.age > edge.life) edge = null; }
        if (!quiet && edgeT <= 0 && edge == null && heart < 0.3) {
            edgeT = EDGE_EVENT_MIN + rnd.nextDouble() * (EDGE_EVENT_MAX - EDGE_EVENT_MIN);
            Edge e = new Edge();
            e.left = rnd.nextBoolean();
            e.y = 140 + rnd.nextDouble() * 360;
            e.figure = rnd.nextDouble() < 0.35;
            e.life = 0.45 + rnd.nextDouble() * 0.6;
            edge = e;
        }
    }

    /** Back to the normal music volume (call when leaving a map or dying). */
    public void restoreMusic() {
        if (musicTouched) { music = MUSIC_NORMAL; BackGroundMusic.setVolume(MUSIC_NORMAL); musicTouched = false; }
        music = MUSIC_NORMAL;
    }

    /** Small screen shake when badly hurt (0 when healthy). */
    public double shakeAmount() {
        return hpFrac < 0.35 ? (0.35 - hpFrac) / 0.35 * 2.6 : 0;
    }
    public double shakeX() {
        return (rnd.nextDouble() * 2 - 1) * shakeAmount();
    }
    public double shakeY() {
        return (rnd.nextDouble() * 2 - 1) * shakeAmount();
    }

    // ------------------------------------------------------------------ colour grade (screen space)
    /**
     * Cold blue-green wash that thins out near the player, plus warm pools: the player's own glow, the flashlight
     * and every map lamp (which flicker, and die when the Phantasm is near).
     */
    public void drawGrade(Graphics2D g, int w, int h, double px, double py, boolean beamOn, double aim,
                          List<Lighting.Light> lights, double camX, double camY) {
        Composite old = g.getComposite();
        Paint oldPaint = g.getPaint();
        // the cold wash: lightest around you, heaviest at the edges
        double gr = Math.max(w, h) * 0.62;                                  // the grade reaches full strength this far from you
        double rImg = gr + Math.max(w, h);                                  // the cached image is big enough to cover the whole screen from anywhere
        if (gradeImg == null) {
            gradeImg = new java.awt.image.BufferedImage(1024, 1024, java.awt.image.BufferedImage.TYPE_INT_ARGB);
            Graphics2D gi = gradeImg.createGraphics();
            gi.setPaint(new RadialGradientPaint(new Point2D.Double(512, 512), 512f, new float[] { (float) (0.12 * gr / rImg), (float) (gr / rImg), 1f },
                    new Color[] { new Color(GRADE.getRed(), GRADE.getGreen(), GRADE.getBlue(), GRADE_BASE),
                                  new Color(GRADE.getRed(), GRADE.getGreen(), GRADE.getBlue(), GRADE_EDGE),
                                  new Color(GRADE.getRed(), GRADE.getGreen(), GRADE.getBlue(), GRADE_EDGE) }));
            gi.fillRect(0, 0, 1024, 1024);
            gi.dispose();
        }
        Object interp = g.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setComposite(AlphaComposite.SrcOver);
        g.drawImage(gradeImg, (int) (px - rImg), (int) (py - rImg), (int) (2 * rImg), (int) (2 * rImg), null);
        // a touch of grey to drain the saturation
        g.setColor(new Color(70, 78, 80, 38));
        g.fillRect(0, 0, w, h);

        // warm pools of light
        warm(g, px, py, 120, 46);                                           // you always carry a little warmth
        if (beamOn) {
            warm(g, px + Math.cos(aim) * 150, py + Math.sin(aim) * 150, 230, 62);
            warm(g, px + Math.cos(aim) * 330, py + Math.sin(aim) * 330, 190, 38);
        }
        if (lights != null && !lite) {
            for (Lighting.Light l : lights) {
                double sx = l.x - camX, sy = l.y - camY;
                if (sx < -400 || sy < -400 || sx > w + 400 || sy > h + 400) continue;
                double k = lampLevel(l);
                if (k <= 0.02) continue;
                Color c = l.color == null ? WARM : l.color;
                warmColor(g, sx, sy, Math.max(90, l.radius * 0.75), (int) (70 * k), c);
            }
        }
        g.setPaint(oldPaint);
        g.setComposite(old);
        if (interp != null) g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, interp);
    }

    private void warm(Graphics2D g, double x, double y, double r, int alpha) {
        warmColor(g, x, y, r, alpha, WARM);
    }

    private void warmColor(Graphics2D g, double x, double y, double r, int alpha, Color c) {
        java.awt.image.BufferedImage im = glowImgs.computeIfAbsent(c.getRGB() & 0xFFFFFF,
                k -> radial(128, new Color(c.getRed(), c.getGreen(), c.getBlue(), 255), new Color(c.getRed(), c.getGreen(), c.getBlue(), 0), 0f));
        blit(g, im, x, y, r, Math.max(0, Math.min(255, alpha)) / 255f);
    }

    /** 0 (dark) .. 1 (full): a lamp's brightness. It trembles by itself, stutters when the Phantasm is close, and dies when it is very close. */
    private double lampLevel(Lighting.Light l) {
        double k = 0.9 + 0.1 * Math.sin(clock * 7 + l.phase) * (0.5 + l.flicker);
        double dm = 1e9;
        for (double[] m : monstersNear) dm = Math.min(dm, Math.hypot(m[0] - l.x, m[1] - l.y));
        if (dm < 3.5 * T) return 0;                                           // out
        if (dm < 8 * T) {                                                     // stutters
            double s = Math.sin(clock * 31 + l.phase * 5) + Math.sin(clock * 17 + l.phase);
            return s > 0.2 ? k * 0.9 : k * 0.08;
        }
        return k;
    }

    // ------------------------------------------------------------------ fog and dust (screen space)
    private static final class Mote { double x, y, vx, vy, ph, size; }
    private final List<Mote> motes = new ArrayList<>();
    private double lastDust;

    public void drawFogAndDust(Graphics2D g, int w, int h, double px, double py, boolean beamOn, double aim) {
        SmokeOverlay.draw(g, w, h, FOG_STRENGTH);                              // slow drifting fog over the floor (stays on even in lite mode)
        if (lite) { motes.clear(); return; }
        double now = clock, dt = Math.max(0, Math.min(0.1, now - lastDust));
        lastDust = now;
        if (!beamOn) { motes.clear(); return; }
        final double range = 430, half = 0.5;
        while (motes.size() < 46) motes.add(spawn(px, py, aim, range, half));
        Composite old = g.getComposite();
        for (int i = 0; i < motes.size(); i++) {
            Mote m = motes.get(i);
            m.x += (m.vx + Math.sin(now * 0.7 + m.ph) * 4) * dt;
            m.y += (m.vy + Math.cos(now * 0.6 + m.ph) * 4) * dt;
            double dx = m.x - px, dy = m.y - py, d = Math.hypot(dx, dy);
            double da = Math.atan2(Math.sin(Math.atan2(dy, dx) - aim), Math.cos(Math.atan2(dy, dx) - aim));
            if (d > range || d < 25 || Math.abs(da) > half) { motes.set(i, spawn(px, py, aim, range, half)); continue; }
            double fade = Math.min(1, (range - d) / 120.0) * Math.min(1, (half - Math.abs(da)) / 0.15);
            double tw = 0.55 + 0.45 * Math.sin(now * 3 + m.ph * 7);
            g.setColor(new Color(235, 230, 205, (int) (95 * fade * tw)));
            g.fill(new Ellipse2D.Double(m.x - m.size / 2, m.y - m.size / 2, m.size, m.size));
        }
        g.setComposite(old);
    }

    // ---- fog banks: soft patches of mist spread over the WHOLE map (not just the screen), drifting slowly
    private BufferedImage fogBlob;

    private BufferedImage fogBlob() {
        if (fogBlob == null) {
            int n = 192;
            fogBlob = new BufferedImage(n, n, BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < n; y++) for (int x = 0; x < n; x++) {
                double r = Math.hypot(x - n / 2.0, y - n / 2.0) / (n / 2.0);
                double a = r >= 1 ? 0 : Math.pow(1 - r, 1.8) * 0.9;
                fogBlob.setRGB(x, y, ((int) (a * 255) << 24) | (200 << 16) | (212 << 8) | 208);
            }
        }
        return fogBlob;
    }

    public void drawFogBanks(Graphics2D g, double camX, double camY, double zoom, int w, int h) {
        if (lite) return;
        final int CELL = 330;
        BufferedImage blob = fogBlob();
        Composite old = g.getComposite();
        Object interp = g.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        int c0 = (int) Math.floor(camX / CELL) - 1, c1 = (int) Math.floor((camX + w / zoom) / CELL) + 1;
        int r0 = (int) Math.floor(camY / CELL) - 1, r1 = (int) Math.floor((camY + h / zoom) / CELL) + 1;
        for (int c = c0; c <= c1; c++) for (int r = r0; r <= r1; r++) {
            long hs = c * 374761393L + r * 668265263L + floorSeed;
            hs = (hs ^ (hs >>> 13)) * 1274126177L;
            hs ^= hs >>> 16;
            if ((hs & 7) < 3) continue;                                       // about 60% of the cells hold a bank
            double f1 = ((hs >>> 8) & 255) / 255.0, f2 = ((hs >>> 16) & 255) / 255.0, f3 = ((hs >>> 24) & 255) / 255.0, f4 = ((hs >>> 32) & 255) / 255.0;
            double wx = (c + 0.2 + 0.6 * f1) * CELL + Math.sin(clock * 0.07 + f2 * 6.28) * 50;
            double wy = (r + 0.2 + 0.6 * f2) * CELL + Math.cos(clock * 0.06 + f1 * 6.28) * 40;
            double size = (300 + f3 * 240) * zoom;
            float a = (float) ((0.07 + 0.05 * f4) * (0.75 + 0.25 * Math.sin(clock * 0.25 + f2 * 9)));
            g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, a));
            g.drawImage(blob, (int) ((wx - camX) * zoom - size / 2), (int) ((wy - camY) * zoom - size / 2), (int) size, (int) size, null);
        }
        g.setComposite(old);
        if (interp != null) g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, interp);
    }

    private long floorSeed = 0x5EED;
    public void setFogSeed(int floor) {
        floorSeed = floor * 7919L + 17;
    }

    private Mote spawn(double px, double py, double aim, double range, double half) {
        Mote m = new Mote();
        double a = aim + (rnd.nextDouble() * 2 - 1) * half * 0.95, d = 40 + rnd.nextDouble() * (range - 60);
        m.x = px + Math.cos(a) * d;
        m.y = py + Math.sin(a) * d;
        m.vx = (rnd.nextDouble() - 0.5) * 8;
        m.vy = (rnd.nextDouble() - 0.5) * 8 - 3;
        m.ph = rnd.nextDouble() * 6.28;
        m.size = 1.6 + rnd.nextDouble() * 2.2;
        return m;
    }

    // ------------------------------------------------------------------ screen-edge tricks and low health (screen space, after the vignette)
    private static final class Edge { boolean left, figure; double y, age, life; }
    private Edge edge;

    public void drawEdge(Graphics2D g, int w, int h) {
        Composite old = g.getComposite();
        // hurt: the edges darken and throb with the heartbeat
        if (hpFrac < 0.4) {
            double sev = (0.4 - hpFrac) / 0.4;
            double pulse = 0.6 + 0.4 * Math.sin(clock * (4 + 6 * sev));
            int a = (int) Math.min(235, 150 * sev * pulse + 40 * sev);
            if (hurtImg == null) hurtImg = radial(256, new Color(60, 0, 0, 0), new Color(25, 0, 0, 255), 0.35f);
            Object ip = g.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            double rr = Math.hypot(w, h) * 0.55;
            blit(g, hurtImg, w / 2.0, h / 2.0, rr, a / 255f);
            if (ip != null) g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, ip);
        }
        // something at the very edge of your sight
        if (edge != null) {
            double u = edge.age / edge.life;
            double a = Math.sin(Math.PI * Math.min(1, u)) * (0.75 + 0.25 * Math.sin(clock * 55));   // fades in and out, flickers
            int x = edge.left ? 26 : w - 26;
            int y = (int) edge.y;
            g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, (float) Math.max(0, Math.min(1, a))));
            if (edge.figure) {                                              // a tall shape that is not quite a person
                g.setColor(new Color(4, 6, 8, 235));
                g.fillRoundRect(x - 15, y - 62, 30, 124, 20, 20);
                g.fillOval(x - 12, y - 82, 24, 28);
                g.setColor(new Color(120, 140, 145, 90));
                g.drawRoundRect(x - 15, y - 62, 30, 124, 20, 20);
            }
            for (int s = -1; s <= 1; s += 2) {                              // eyes
                g.setColor(new Color(205, 225, 215));
                g.fill(new Ellipse2D.Double(x + s * 8 - 5, y - 70 + (edge.figure ? 0 : 70) - 3, 10, 6));
                g.setColor(new Color(10, 10, 10));
                g.fill(new Ellipse2D.Double(x + s * 8 - 2, y - 70 + (edge.figure ? 0 : 70) - 2, 4, 4));
            }
        }
        g.setComposite(old);
    }

    // ------------------------------------------------------------------ clutter on the floor (world space)
    private static final class Decal { int kind; double x, y, rot, size; long seed; }
    private final Map<Integer, List<Decal>> decals = new HashMap<>();

    private List<Decal> decalsFor(int floor, GameMap map) {
        List<Decal> list = decals.get(floor);
        if (list != null) return list;
        list = new ArrayList<>();
        CollisionMap col = map.getCollision();
        Random r = new Random(floor * 7919L + 13);
        int cols = col.getCols(), rows = col.getRows(), blood = 0, claw = 0, paper = 0, furn = 0;
        for (int y = 2; y < rows - 2; y++) for (int x = 2; x < cols - 2; x++) {
            if (col.isSolidTile(x, y)) continue;
            boolean wall = col.isSolidTile(x - 1, y) || col.isSolidTile(x + 1, y) || col.isSolidTile(x, y - 1) || col.isSolidTile(x, y + 1);
            Decal d = new Decal();
            d.x = x * T + 8 + r.nextDouble() * (T - 16);
            d.y = y * T + 8 + r.nextDouble() * (T - 16);
            d.rot = r.nextDouble() * Math.PI * 2;
            d.seed = r.nextLong();
            d.size = 0.8 + r.nextDouble() * 0.7;
            double roll = r.nextDouble();
            if (wall && roll < 0.020) { d.kind = 1; claw++; }
            else if (roll < 0.016) { d.kind = 0; blood++; }
            else if (roll < 0.045) { d.kind = 2; paper++; }
            else if (wall && roll < 0.060) { d.kind = 3; furn++; }
            else continue;
            list.add(d);
        }
        decals.put(floor, list);
        return list;
    }

    /** Floor clutter, drawn right after the floor tiles (world space; the caller has already translated by the camera). */
    public void drawDecals(Graphics2D g, int floor, GameMap map, int cx, int cy, int vw, int vh) {
        if (floor == MapRegistry.HOSPITAL) return;
        AffineTransform keep = g.getTransform();
        Object aa = g.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        for (Decal d : decalsFor(floor, map)) {
            if (d.x < cx - 60 || d.y < cy - 60 || d.x > cx + vw + 60 || d.y > cy + vh + 60) continue;
            g.translate(d.x, d.y);
            g.rotate(d.rot);
            switch (d.kind) {
                case 0: blood(g, d); break;
                case 1: claw(g, d); break;
                case 2: paper(g, d); break;
                default: furniture(g, d);
                break;
            }
            g.setTransform(keep);
        }
        if (aa != null) g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, aa);
    }

    private void blood(Graphics2D g, Decal d) {
        Random r = new Random(d.seed);
        double s = 11 * d.size;
        g.setColor(new Color(58, 6, 8, 170));
        g.fill(new Ellipse2D.Double(-s, -s * 0.7, s * 2, s * 1.4));
        for (int i = 0; i < 5; i++) {                                         // splatter and drag marks
            double a = r.nextDouble() * 6.28, dist = s * (0.9 + r.nextDouble() * 1.4), sz = 2 + r.nextDouble() * 4;
            g.setColor(new Color(70, 8, 10, 150));
            g.fill(new Ellipse2D.Double(Math.cos(a) * dist - sz / 2, Math.sin(a) * dist - sz / 2, sz, sz * 0.8));
        }
        g.setColor(new Color(95, 12, 14, 120));
        g.fill(new Ellipse2D.Double(-s * 0.5, -s * 0.35, s, s * 0.7));
    }

    private void claw(Graphics2D g, Decal d) {                                // three long gouges
        g.setStroke(new BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        for (int i = -1; i <= 1; i++) {
            g.setColor(new Color(12, 8, 6, 190));
            g.drawLine((int) (i * 7), -16, (int) (i * 7 + i * 2), 16);
            g.setColor(new Color(150, 130, 105, 70));
            g.drawLine((int) (i * 7 + 2), -15, (int) (i * 7 + i * 2 + 2), 15);
        }
    }

    private void paper(Graphics2D g, Decal d) {
        double w = 12 * d.size, h = 16 * d.size;
        g.setColor(new Color(0, 0, 0, 60));
        g.fillRect((int) (-w / 2 + 2), (int) (-h / 2 + 2), (int) w, (int) h);
        g.setColor(new Color(176, 170, 150, 215));
        g.fillRect((int) (-w / 2), (int) (-h / 2), (int) w, (int) h);
        g.setColor(new Color(70, 62, 50, 140));
        for (int i = 0; i < 4; i++) g.drawLine((int) (-w / 2 + 2), (int) (-h / 2 + 3 + i * h / 5), (int) (w / 2 - 2), (int) (-h / 2 + 3 + i * h / 5));
    }

    /** A table or chair tipped over on its side, seen from above. */
    private void furniture(Graphics2D g, Decal d) {
        boolean table = (d.seed & 1) == 0;
        double w = (table ? 46 : 22) * d.size, h = (table ? 28 : 22) * d.size;
        g.setColor(new Color(0, 0, 0, 90));
        g.fill(new java.awt.geom.RoundRectangle2D.Double(-w / 2 + 4, -h / 2 + 5, w, h, 5, 5));
        g.setColor(new Color(58, 40, 28));
        g.fill(new java.awt.geom.RoundRectangle2D.Double(-w / 2, -h / 2, w, h, 5, 5));
        g.setColor(new Color(92, 66, 44));
        g.fill(new java.awt.geom.RoundRectangle2D.Double(-w / 2 + 3, -h / 2 + 3, w - 6, h - 6, 4, 4));
        g.setColor(new Color(30, 20, 14));
        g.setStroke(new BasicStroke(3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        if (table) { g.drawLine((int) (w / 2), (int) (-h / 3), (int) (w / 2 + 12), (int) (-h / 3 - 4)); g.drawLine((int) (w / 2), (int) (h / 3), (int) (w / 2 + 14), (int) (h / 3 + 3)); }
        else { g.fillRect((int) (-w / 2 - 4), (int) (-h / 2), 5, (int) h); g.drawLine((int) (w / 2), (int) (-h / 2 + 3), (int) (w / 2 + 10), (int) (-h / 2 - 3)); }
    }
}
