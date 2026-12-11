package filecode;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.EnumMap;
import java.util.List;
import java.util.Random;
import javax.imageio.ImageIO;

/**
 * A searchable piece of furniture. The cabinet art itself lives in your Tiled map; this object sits on top of it
 * (same footprint) and adds the hold-E search: a size-based timer, a chance to drop the Iron Key, and the
 * "searched" flag that stops repeated looting.
 *
 *   SMALL  : 1.5 s,  8 % key chance
 *   MEDIUM : 3.0 s, 15 % key chance
 *   LARGE  : 5.0 s, 25 % key chance   (wardrobes)
 */
public class Cabinet {
    public enum Size {
        SMALL(1.5, 0.08, "small cabinet"), MEDIUM(3.0, 0.15, "cabinet"), LARGE(5.0, 0.25, "wardrobe");

        public final double searchSeconds, keyChance;
        public final String label;

        Size(double searchSeconds, double keyChance, String label) {
            this.searchSeconds = searchSeconds;
            this.keyChance = keyChance;
            this.label = label;
        }
    }

    // [LESSON: OOP 1 | Encapsulation]
    // Private state; related fields are managed within this class.
    private static final Font FONT = new Font(Font.MONOSPACED, Font.BOLD, 12);

    // ---- sprites: assets/sprites/cabinet_<small|medium|large>.png (closed) and ..._open.png (looted) ----
    // [LESSON: DSA | EnumMap]
    // Key-value collection specialized for enum keys.
    private static final EnumMap<Size, BufferedImage[]> ART = new EnumMap<>(Size.class);

    /** Loads a PNG from the classpath (e.g. "/assets/sprites/key_bronze.png"). Returns null if it is missing. */
    public static BufferedImage loadSprite(String path) {
        try (InputStream in = Cabinet.class.getResourceAsStream(path)) {
            return in == null ? null : ImageIO.read(in);
        } catch (IOException e) {
            return null;
        }
    }

    private static synchronized BufferedImage[] art(Size s) {
        // [LESSON: DSA | Array]
        // a stores indexed BufferedImage data in a fixed-length array.
        BufferedImage[] a = ART.get(s);
        if (a == null) {
            String base = "/assets/sprites/cabinet_" + s.name().toLowerCase();
            a = new BufferedImage[] {loadSprite(base + ".png"), loadSprite(base + "_open.png")};
            ART.put(s, a);
        }
        return a;
    }

    /** High-quality downscale in halving steps (plain nearest/bilinear shimmers on big reductions). */
    private static BufferedImage scaled(BufferedImage src, int w, int h) {
        BufferedImage cur = src;
        int cw = src.getWidth(), ch = src.getHeight();
        while (cw > w * 2 || ch > h * 2) {
            cw = Math.max(w, cw / 2);
            ch = Math.max(h, ch / 2);
            cur = resize(cur, cw, ch);
        }
        return resize(cur, w, h);
    }

    private static BufferedImage resize(BufferedImage src, int w, int h) {
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(src, 0, 0, w, h, null);
        g.dispose();
        return out;
    }

    public final Rectangle bounds;      // footprint in map pixels
    public final Size size;
    private boolean searched;           // true once a search has completed: it can never be looted again
    private boolean hadKey;
    private double progress;            // seconds of the current hold
    private BufferedImage closedImg, openImg;   // sprites scaled to this cabinet's footprint
    private boolean artReady;

    /** col/row = top-left tile, wTiles/hTiles = footprint in 50px tiles. */
    public Cabinet(int col, int row, int wTiles, int hTiles, Size size) {
        int t = GameMap.TILE;
        this.bounds = new Rectangle(col * t, row * t, Math.max(1, wTiles) * t, Math.max(1, hTiles) * t);
        this.size = size;
    }

    public boolean isSearched() {
        return searched;
    }
    public boolean hadKey() {
        return hadKey;
    }
    public String getLabel() {
        return size.label;
    }
    public double getProgress01() {
        return Math.min(1.0, progress / size.searchSeconds);
    }
    public boolean isBeingSearched() {
        return progress > 0 && !searched;
    }

    /** True if the player's hitbox is within `reach` pixels of the cabinet (i.e. standing in front of it). */
    public boolean inReach(Rectangle2D playerBox, int reach) {
        Rectangle zone = new Rectangle(bounds);
        zone.grow(reach, reach);
        return zone.intersects(playerBox);
    }

    /** The closest cabinet in reach that has not been searched yet, or null. */
    public static Cabinet nearestUnsearched(List<Cabinet> list, Rectangle2D playerBox, int reach) {
        Cabinet best = null;
        double bestD = Double.MAX_VALUE;
        double px = playerBox.getCenterX(), py = playerBox.getCenterY();
        for (Cabinet c : list) {
            if (c.searched || !c.inReach(playerBox, reach)) continue;
            double d = Math.hypot(c.bounds.getCenterX() - px, c.bounds.getCenterY() - py);
            if (d < bestD) { bestD = d; best = c; }
        }
        return best;
    }

    /** Call every frame while E is held. Returns true on the frame the search finishes. */
    public boolean advance(double dt) {
        if (searched) return false;
        progress += dt;
        return progress >= size.searchSeconds;
    }

    /** E was released early (or the player walked away): the search starts over next time. */
    public void cancel() {
        if (!searched) progress = 0;
    }

    /** Finishes the search: marks the cabinet searched and rolls the key. forceKey = bad-luck protection. */
    public boolean complete(Random rnd, boolean forceKey) {
        searched = true;
        progress = 0;
        hadKey = forceKey || rnd.nextDouble() < size.keyChance;
        return hadKey;
    }

    /** Builds the scaled sprites once. The closed sprite is fitted into the footprint; the open one uses the same scale. */
    private void prepareArt() {
        if (artReady) return;
        artReady = true;
        BufferedImage[] a = art(size);
        if (a[0] == null) return;                       // no art file: fall back to the plain outline look
        double s = Math.min(bounds.width / (double) a[0].getWidth(), bounds.height / (double) a[0].getHeight());
        closedImg = scaled(a[0], Math.max(1, (int) Math.round(a[0].getWidth() * s)), Math.max(1, (int) Math.round(a[0].getHeight() * s)));
        if (a[1] != null)
            openImg = scaled(a[1], Math.max(1, (int) Math.round(a[1].getWidth() * s)), Math.max(1, (int) Math.round(a[1].getHeight() * s)));
    }

    /** The cabinet art, bottom-centred on the footprint. Draw it BEFORE the entities so the player stands in front of it. */
    public void drawSprite(Graphics2D g) {
        prepareArt();
        BufferedImage img = searched && openImg != null ? openImg : closedImg;
        if (img == null) return;
        g.drawImage(img, bounds.x + bounds.width / 2 - img.getWidth() / 2, bounds.y + bounds.height - img.getHeight(), null);
    }

    /** Highlight + "Searching..." bar. Draw it AFTER the entities. MAP space (the caller has already translated by the camera). */
    public void drawOverlay(Graphics2D g, boolean near, double clock) {
        prepareArt();
        RoundRectangle2D box = new RoundRectangle2D.Double(bounds.x + 1, bounds.y + 1, bounds.width - 2, bounds.height - 2, 8, 8);
        if (searched) {
            if (closedImg == null) {                                     // no art: dimmed with a tick
                g.setColor(new Color(0, 0, 0, 80));
                g.fill(box);
                g.setColor(new Color(205, 205, 195, 170));
                g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                int cx = bounds.x + bounds.width / 2, cy = bounds.y + bounds.height / 2;
                g.drawLine(cx - 6, cy, cx - 2, cy + 5);
                g.drawLine(cx - 2, cy + 5, cx + 7, cy - 5);
            }
        } else if (near) {                                               // searchable: pulsing outline
            float pulse = (float) (0.55 + 0.45 * Math.sin(clock * 5));
            g.setColor(new Color(255, 232, 140, (int) (150 * pulse)));
            g.setStroke(new BasicStroke(2f));
            g.draw(box);
        }

        if (isBeingSearched()) {                                         // "Searching..." progress bar above the cabinet
            int topY = closedImg != null ? bounds.y + bounds.height - closedImg.getHeight() : bounds.y;
            int w = Math.max(76, bounds.width), x = bounds.x + bounds.width / 2 - w / 2, y = topY - 18;
            g.setFont(FONT);
            FontMetrics fm = g.getFontMetrics();
            String text = "Searching...";
            int tx = bounds.x + bounds.width / 2 - fm.stringWidth(text) / 2;
            g.setColor(new Color(0, 0, 0, 190));
            g.drawString(text, tx + 1, y - 5);
            g.setColor(new Color(255, 240, 190));
            g.drawString(text, tx, y - 6);
            g.setColor(new Color(0, 0, 0, 180));
            g.fillRoundRect(x - 1, y - 1, w + 2, 10, 6, 6);
            g.setColor(new Color(232, 200, 90));
            g.fillRoundRect(x, y, (int) (w * getProgress01()), 8, 5, 5);
        }
    }

    /** Old single-call version, kept so nothing else breaks. */
    public void draw(Graphics2D g, boolean near, double clock) {
        drawSprite(g);
        drawOverlay(g, near, clock);
    }
}
