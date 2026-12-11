package filecode;

import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Composite;
import java.awt.Graphics2D;
import java.awt.RadialGradientPaint;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

/**
 * Dynamic dark lighting. The whole screen is covered by a nearly black overlay; light "punches" holes in it.
 * Every light (player aura, flashlight cone, wall lamps) is a visibility polygon built by ray casting against
 * the CollisionMap, so light stops at walls instead of leaking through them. Lights flicker, and the flashlight
 * stutters when the battery is low. Press F in game to switch the effect off and see the whole map.
 */
public final class Lighting {

    /** A fixed lamp in the world. */
    public static final class Light {
        public final double x, y, radius, flicker, phase;
        public final Color color;

        public Light(double x, double y, double radius, Color color, double flicker) {
            this.x = x;
            this.y = y;
            this.radius = radius;
            this.color = color;
            this.flicker = flicker;
            this.phase = x * 0.013 + y * 0.007;
        }
    }

    // [LESSON: OOP 1 | Encapsulation]
    // Private state; related fields are managed within this class.
    private static final int AMBIENT_ALPHA = 195;      // 255 = pitch black
    private static final double SOFT = 0.25;           // overlay is drawn at 1/4 size, then smooth-scaled
    private static final double RAY_STEP = 10;

    /**
     * Tiles that are solid for walking but do NOT block light (the holes in the floor of floor 2): light and the flashlight
     * beam travel over them, so you can see the far side of a gap. GamePanel sets it for the current floor (null = none).
     */
    public static volatile java.util.function.BiPredicate<Integer, Integer> seeThrough;

    /** MASTER SWITCH for testing: true = darkness is completely disabled (F key and everything else is ignored).
     *  Set to false when you want the dark lighting back. */
    public static final boolean FORCE_OFF = false;

    private boolean enabled = true;                  // the dark is ON by default; H = dark on, L = dark off
    private double smAim = Double.NaN, smStamp = -1;   // smoothed aim so the beam glides instead of jittering
    private BufferedImage overlay, beamBuf;
    private double time, dtLast = 1.0 / 60, beamFade, beamLevel = 1;

    // ---- flashlight beam quality ----
    private static final double BEAM_SCALE = 0.5;       // the beam is painted at half size, then smooth-scaled: soft, band-free edges
    private static final int BEAM_LAYERS = 14;          // many faint cones stacked = a smooth gradient instead of visible steps
    private static final double BEAM_RANGE = 540, BEAM_HALF = 0.62, BEAM_STEP = 0.008;

    /** One glow to paint over the overlay once the holes are punched. */
    private static final class Glow {
        final Path2D poly;
        final double cx, cy, r;
        final Color color;
        final int alpha;
        Glow(Path2D poly, double cx, double cy, double r, Color color, int alpha) {
            this.poly = poly;
            this.cx = cx;
            this.cy = cy;
            this.r = r;
            this.color = color;
            this.alpha = alpha;
        }
    }

    public boolean isEnabled() {
        return enabled && !FORCE_OFF;
    }
    public void toggle() {
        enabled = !enabled;
    }
    public void setEnabled(boolean on) {
        enabled = on;
    }

    /** Eases the aim angle toward the real one (shortest way round) once per frame; both the dark and the haze use it. */
    private double smoothAim(double aim) {
        if (Double.isNaN(smAim)) smAim = aim;
        if (smStamp != time) {
            smStamp = time;
            double d = Math.atan2(Math.sin(aim - smAim), Math.cos(aim - smAim));
            smAim += d * Math.min(1, dtLast * 16);
        }
        return smAim;
    }
    public void update(double dt) {
        time += dt;
        dtLast = Math.max(1e-3, Math.min(0.1, dt));
    }

    /** 1 = steady light, lower = a flicker dip. */
    private double flick(double amount, double phase) {
        double n = Math.sin(time * 23 + phase * 9) * Math.sin(time * 57 + phase * 3);
        double dip = Math.max(0, n - 0.55) * 2.2;
        return Math.max(0.12, 1 - amount * dip);
    }

    /** (chestX, chestY) = the player's body (small aura); (lightX, lightY) = the flashlight lens, offset in front of the player. */
    public void render(Graphics2D g2, int w, int h, CollisionMap map, double camX, double camY, double zoom,
                       double chestX, double chestY, double lightX, double lightY, double aim, boolean flashlight,
                       double battery, List<Light> lights) {
        if (FORCE_OFF || !enabled) return;
        int ow = (int) Math.ceil(w * SOFT), oh = (int) Math.ceil(h * SOFT);
        if (overlay == null || overlay.getWidth() != ow || overlay.getHeight() != oh)
            overlay = new BufferedImage(ow, oh, BufferedImage.TYPE_INT_ARGB_PRE);   // premultiplied = fastest to scale
        Graphics2D o = overlay.createGraphics();
        o.setComposite(AlphaComposite.Src);
        o.setColor(new Color(0, 0, 0, AMBIENT_ALPHA));
        o.fillRect(0, 0, ow, oh);
        o.setComposite(AlphaComposite.DstOut);
        o.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        o.scale(SOFT, SOFT);                      // everything below is written in screen coordinates

        // [LESSON: DSA | ArrayList]
        // Resizable, ordered list.
        List<Glow> glows = new ArrayList<>();
        double viewW = w / zoom, viewH = h / zoom;

        // ---- fixed lamps (only those that can touch the screen) ----
        for (Light l : lights) {
            if (l.x + l.radius < camX || l.x - l.radius > camX + viewW || l.y + l.radius < camY || l.y - l.radius > camY + viewH) continue;
            double f = flick(l.flicker, l.phase);
            Path2D poly = visibility(map, l.x, l.y, 0, Math.PI * 2, l.radius, 56, camX, camY, zoom);
            double cx = (l.x - camX) * zoom, cy = (l.y - camY) * zoom, r = l.radius * zoom;
            punch(o, poly, cx, cy, r, (int) (205 * f));
            glows.add(new Glow(poly, cx, cy, r, l.color, (int) (62 * f)));
        }

        // ---- the player's small aura: you can always make out your immediate surroundings ----
        double aura = flashlight ? 165 : 190;
        Path2D auraPoly = visibility(map, chestX, chestY, 0, Math.PI * 2, aura, 96, camX, camY, zoom);
        double sx = (chestX - camX) * zoom, sy = (chestY - camY) * zoom;
        punch(o, auraPoly, sx, sy, aura * zoom, 235);

        // ---- flashlight: a wide dim cone plus a narrow bright core ----
        if (flashlight) {
            double f = battery < 30 ? flick(0.95, 1.7) : flick(0.12, 1.7);
            double lsx = (lightX - camX) * zoom, lsy = (lightY - camY) * zoom;
            double sa = smoothAim(aim);
            int n = (int) Math.round(2 * BEAM_HALF / BEAM_STEP);           // one fine ray sweep shared by every layer

            // [LESSON: DSA | Array]
            // dist stores indexed double data in a fixed-length array.
            double[] dist = new double[n + 1];
            for (int i = 0; i <= n; i++) dist[i] = castRay(map, lightX, lightY, sa - BEAM_HALF + i * BEAM_STEP, BEAM_RANGE);
            int L = 9;                                                      // nine stacked cones, narrow to wide: no hard cone edge
            Path2D last = null;
            for (int i = 0; i < L; i++) {
                double t = i / (double) (L - 1);
                double half = 0.14 + t * (BEAM_HALF - 0.14);
                double range = BEAM_RANGE - t * 120;
                Path2D.Double cone = new Path2D.Double();
                cone.moveTo(lsx, lsy);
                for (int j = 0; j <= n; j++) {
                    double off = -BEAM_HALF + j * BEAM_STEP;
                    if (Math.abs(off) > half) continue;
                    double d = Math.min(dist[j], range), ang = sa + off;
                    cone.lineTo((lightX + Math.cos(ang) * d - camX) * zoom, (lightY + Math.sin(ang) * d - camY) * zoom);
                }
                cone.closePath();
                punch(o, cone, lsx, lsy, range * zoom, (int) (62 * f));      // each layer clears part of the dark: the middle ends up almost fully clear
                last = cone;
            }
            glows.add(new Glow(last, lsx, lsy, BEAM_RANGE * zoom * 0.8, new Color(255, 244, 205), (int) (10 * f)));
        }

        // ---- warm / coloured glow, painted into the same overlay over the holes we just punched ----
        o.setComposite(AlphaComposite.SrcOver);
        for (Glow gl : glows) {
            Color c = gl.color;
            o.setPaint(new RadialGradientPaint(new Point2D.Double(gl.cx, gl.cy), (float) gl.r, new float[] {0f, 1f},
                    new Color[] {new Color(c.getRed(), c.getGreen(), c.getBlue(), Math.max(0, Math.min(255, gl.alpha))),
                                 new Color(c.getRed(), c.getGreen(), c.getBlue(), 0)}));
            o.fill(gl.poly);
        }
        o.dispose();

        // one smooth upscale of the low-res overlay gives soft light edges at very little cost
        Object oldHint = g2.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g2.drawImage(overlay, 0, 0, w, h, null);
        if (oldHint != null) g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, oldHint);
    }

    /**
     * Volumetric flashlight haze. Works even when darkness is off (FORCE_OFF): a soft white cone drawn over the world.
     * Smoothness: one fine ray sweep shared by 14 stacked cones, painted into a half-size buffer and bilinear-scaled up,
     * rays stop exactly at walls (binary refinement), the beam fades in/out when toggled and flicker eases instead of snapping.
     */
    public void renderFlashlightBeam(Graphics2D g2, int w, int h, CollisionMap map, double camX, double camY,
                                     double zoom, double px, double py, double aim, boolean on, double battery) {
        aim = smoothAim(aim);
        beamFade += ((on ? 1 : 0) - beamFade) * Math.min(1, dtLast * 10);
        if (beamFade < 0.02) { beamFade = 0; return; }

        double shimmer = 0.95 + 0.04 * Math.sin(time * 31) + 0.02 * Math.sin(time * 77);
        double f = shimmer * (battery < 30 ? flick(0.95, 1.7) : flick(0.30, 1.7));
        if (battery < 15) f *= 0.55 + battery / 40.0;                 // dying battery dims too
        f = Math.max(0, Math.min(1.1, f));
        beamLevel += (f - beamLevel) * Math.min(1, dtLast * 20);       // flicker eases in/out a little instead of snapping
        double level = beamLevel * beamFade;

        int n = (int) Math.round(2 * BEAM_HALF / BEAM_STEP);           // one ray sweep for every layer
        double[] dist = new double[n + 1];
        for (int i = 0; i <= n; i++) dist[i] = castRay(map, px, py, aim - BEAM_HALF + i * BEAM_STEP, BEAM_RANGE);

        int bw = (int) Math.ceil(w * BEAM_SCALE), bh = (int) Math.ceil(h * BEAM_SCALE);
        if (beamBuf == null || beamBuf.getWidth() != bw || beamBuf.getHeight() != bh)
            beamBuf = new BufferedImage(bw, bh, BufferedImage.TYPE_INT_ARGB_PRE);
        Graphics2D b = beamBuf.createGraphics();
        b.setComposite(AlphaComposite.Clear);
        b.fillRect(0, 0, bw, bh);
        b.setComposite(AlphaComposite.SrcOver);
        b.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        b.scale(BEAM_SCALE, BEAM_SCALE);                               // everything below is in screen coordinates

        double sx = (px - camX) * zoom, sy = (py - camY) * zoom;
        for (int i = 0; i < BEAM_LAYERS; i++) {
            double t = i / (double) (BEAM_LAYERS - 1);
            double half = 0.10 + t * (BEAM_HALF - 0.10);
            double range = BEAM_RANGE - t * 60;
            Path2D.Double cone = new Path2D.Double();
            cone.moveTo(sx, sy);
            for (int j = 0; j <= n; j++) {
                double off = -BEAM_HALF + j * BEAM_STEP;
                if (Math.abs(off) > half) continue;
                double d = Math.min(dist[j], range), ang = aim + off;
                cone.lineTo((px + Math.cos(ang) * d - camX) * zoom, (py + Math.sin(ang) * d - camY) * zoom);
            }
            cone.closePath();
            double a = 3.5 * level;                                          // the white haze is only a faint hint now: it must not wash out the floor
            b.setPaint(new RadialGradientPaint(new Point2D.Double(sx, sy), (float) (range * zoom),
                    new float[] {0f, 0.22f, 0.6f, 1f},
                    new Color[] {new Color(255, 250, 235, alpha(a * 2.0)), new Color(252, 248, 232, alpha(a * 1.1)),
                                 new Color(238, 240, 236, alpha(a * 0.5)), new Color(235, 238, 235, 0)}));
            b.fill(cone);
        }
        double pool = 46 * zoom;                                       // small hot spot at the lens
        b.setPaint(new RadialGradientPaint(new Point2D.Double(sx, sy), (float) pool, new float[] {0f, 1f},
                new Color[] {new Color(255, 250, 230, alpha(26 * level)), new Color(255, 250, 230, 0)}));
        b.fill(new java.awt.geom.Ellipse2D.Double(sx - pool, sy - pool, pool * 2, pool * 2));
        b.dispose();

        Object oldHint = g2.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
        Composite oldC = g2.getComposite();
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g2.setComposite(AlphaComposite.SrcOver);
        g2.drawImage(beamBuf, 0, 0, w, h, null);
        g2.setComposite(oldC);
        if (oldHint != null) g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, oldHint);
    }

    private static int alpha(double v) {
        return (int) Math.max(0, Math.min(255, v));
    }

    /** True if the point stops light: solid, except for tiles registered as see-through (holes in the floor). */
    private static boolean blocks(CollisionMap map, double x, double y) {
        if (!map.isSolidPixel(x, y)) return false;
        java.util.function.BiPredicate<Integer, Integer> st = seeThrough;
        return st == null || !st.test((int) Math.floor(x / GameMap.TILE), (int) Math.floor(y / GameMap.TILE));
    }

    /** Distance a ray travels before it hits a wall (or `range`). Steps coarsely, then pins the hit down by bisection. */
    private static double castRay(CollisionMap map, double ox, double oy, double ang, double range) {
        double cos = Math.cos(ang), sin = Math.sin(ang), d = 0;
        while (d < range && !blocks(map, ox + cos * d, oy + sin * d)) d += RAY_STEP;
        if (d < range) {
            double lo = Math.max(0, d - RAY_STEP), hi = d;
            for (int i = 0; i < 5; i++) {
                double mid = (lo + hi) / 2;
                if (blocks(map, ox + cos * mid, oy + sin * mid)) hi = mid; else lo = mid;
            }
            d = hi;
        }
        return Math.min(range, d + 6);                                 // end slightly inside the wall so its face lights up
    }

    private static void punch(Graphics2D o, Path2D poly, double cx, double cy, double r, int alpha) {
        int a = Math.max(0, Math.min(255, alpha));
        o.setPaint(new RadialGradientPaint(new Point2D.Double(cx, cy), (float) Math.max(1, r), new float[] {0f, 0.55f, 1f},
                new Color[] {new Color(255, 255, 255, a), new Color(255, 255, 255, (int) (a * 0.55)), new Color(255, 255, 255, 0)}));
        o.fill(poly);
    }

    /**
     * Visibility polygon in SCREEN coordinates: rays from (ox,oy) between angles a0..a1 walk in small steps
     * until they hit a solid tile or reach the range. Rays end slightly inside the wall so wall faces light up.
     */
    private static Path2D visibility(CollisionMap map, double ox, double oy, double a0, double a1, double range, int rays,
                                     double camX, double camY, double zoom) {
        boolean cone = (a1 - a0) < Math.PI * 2 - 0.01;
        Path2D.Double p = new Path2D.Double();
        if (cone) p.moveTo((ox - camX) * zoom, (oy - camY) * zoom);
        for (int i = 0; i <= rays; i++) {
            double ang = a0 + (a1 - a0) * i / rays;
            double cos = Math.cos(ang), sin = Math.sin(ang), d = castRay(map, ox, oy, ang, range);
            double ex = (ox + cos * d - camX) * zoom, ey = (oy + sin * d - camY) * zoom;
            if (i == 0 && !cone) p.moveTo(ex, ey); else p.lineTo(ex, ey);
        }
        p.closePath();
        return p;
    }
}
