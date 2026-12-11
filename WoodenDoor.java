package filecode;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.Map;
import javax.imageio.ImageIO;

/**
 * Animated wooden double door for Phantasm (50px tiles).
 *
 * Sprite sheets: wooden_door_h.png / wooden_door_v.png
 *   7 frames per row (frame 0 = closed ... frame 6 = fully open), each frame 100x100.
 *   Row 0 = normal door, row 1 = aged/bloodied door (the "variant" property).
 *   The door is drawn centred on its footprint (100x50 horizontal / 50x100 vertical).
 *
 * Collision: the door is solid while closed and while the swing is still under ~45 deg.
 * Your Collision layer stays 0 on the door tiles - ask door.blocks(rect) instead.
 */
public class WoodenDoor {
    public static final int FRAMES = 7;
    public static final int FRAME_SIZE = 100;
    public static final double FRAMES_PER_SECOND = 14.0;   // swing takes ~0.43s

    // [LESSON: OOP 1 | Encapsulation]
    // Private state; related fields are managed within this class.
    private static final double SOLID_BELOW = 3.0;          // frame index at which it becomes walkable

    private static BufferedImage sheetH, sheetV;

    public static final int MAX_HP = 3;                     // monster needs this many hits to break a door
    private int hp = MAX_HP;
    private boolean broken;
    private double shake, flash;
    private static Rectangle closedH, closedV;              // opaque box of the CLOSED frame (used to remove gaps)

    public boolean isBroken() {
        return broken;
    }
    /** false = monsters can never get through (locked iron doors): their path finder routes around it. */
    public boolean isBreakable() {
        return true;
    }
    public int getHp() {
        return hp;
    }

    /** One monster hit. Returns true if this hit broke the door down. */
    public boolean hit() {
        if (broken) return false;
        hp--;
        shake = 0.25;
        flash = 0.12;
        if (hp <= 0) { broken = true; open = true; return true; }
        return false;
    }

    private static Rectangle opaqueBox(BufferedImage s) {
        int x0 = FRAME_SIZE, y0 = FRAME_SIZE, x1 = -1, y1 = -1;
        for (int y = 0; y < Math.min(FRAME_SIZE, s.getHeight()); y++)
            for (int x = 0; x < Math.min(FRAME_SIZE, s.getWidth()); x++)
                if ((s.getRGB(x, y) >>> 24) > 16) {
                    x0 = Math.min(x0, x);
                    y0 = Math.min(y0, y);
                    x1 = Math.max(x1, x);
                    y1 = Math.max(y1, y);
                }
        return x1 < 0 ? new Rectangle(0, 0, FRAME_SIZE, FRAME_SIZE) : new Rectangle(x0, y0, x1 - x0 + 1, y1 - y0 + 1);
    }

    /** Loads the sprites from src/assets/maps/ once (GameMap.load calls this). Safe to call repeatedly. */
    public static void ensureSprites() {
        if (sheetH != null && sheetV != null) return;

        // [LESSON: DSA | Array]
        // dirs stores indexed String data in a fixed-length array.
        String[] dirs = {"/assets/maps/", "/assets/", "/maps/", "/"};
        for (String dir : dirs) {
            try { loadSprites(dir + "wooden_door_h.png", dir + "wooden_door_v.png"); return; }
            catch (IOException e) { /* try next folder */ }
        }
        System.err.println("[WoodenDoor] wooden_door_h.png / wooden_door_v.png not found - put them in src/assets/maps/");
    }

    /** Tries a file path first, then the classpath. */
    public static void loadSprites(String horizontalPath, String verticalPath) throws IOException {
        sheetH = read(horizontalPath);
        sheetV = read(verticalPath);
        closedH = opaqueBox(sheetH);
        closedV = opaqueBox(sheetV);
    }

    private static BufferedImage read(String path) throws IOException {
        File f = new File(path);
        if (f.exists()) return ImageIO.read(f);
        InputStream in = WoodenDoor.class.getResourceAsStream(path.startsWith("/") ? path : "/" + path);
        if (in == null) throw new IOException("Door sprite not found: " + path);
        return ImageIO.read(in);
    }

    public final Rectangle bounds;      // footprint in map pixels
    public final boolean vertical;
    public final int variant;           // 0 or 1
    public final boolean flipSwing;     // swing="N" (horizontal) or "W" (vertical)
    private boolean open;               // target state
    private double frame;               // 0..6 animation position

    public WoodenDoor(int x, int y, int w, int h, boolean vertical, boolean open, int variant, boolean flipSwing) {
        int t = GameMap.TILE;                                  // snap the footprint to the tile grid so it meets the walls exactly
        this.bounds = new Rectangle(Math.round(x / (float) t) * t, Math.round(y / (float) t) * t,
                Math.max(t, Math.round(w / (float) t) * t), Math.max(t, Math.round(h / (float) t) * t));
        this.vertical = vertical;
        this.open = open;
        this.variant = Math.max(0, Math.min(1, variant));
        this.flipSwing = flipSwing;
        this.frame = open ? FRAMES - 1 : 0;   // starts already open or closed, no animation
    }

    /**
     * Build a door from a Tiled "wooden_door" object. Pass the object's x/y/width/height and its
     * custom properties as strings, e.g. props.put("open", "true").
     */
    public static WoodenDoor fromTiled(double x, double y, double w, double h, Map<String, String> props) {
        boolean vertical = "vertical".equals(props.getOrDefault("orientation", "horizontal"));
        boolean open = Boolean.parseBoolean(props.getOrDefault("open", "false"));
        int variant = Integer.parseInt(props.getOrDefault("variant", "0"));
        String swing = props.getOrDefault("swing", vertical ? "E" : "S");
        boolean flip = swing.equals("N") || swing.equals("W");
        return new WoodenDoor((int) x, (int) y, (int) w, (int) h, vertical, open, variant, flip);
    }

    public void update(double dt) {
        if (shake > 0) shake -= dt;
        if (flash > 0) flash -= dt;
        if (broken) return;
        double target = open ? FRAMES - 1 : 0;
        if (frame < target) frame = Math.min(target, frame + FRAMES_PER_SECOND * dt);
        else if (frame > target) frame = Math.max(target, frame - FRAMES_PER_SECOND * dt);
    }

    public boolean isOpen()      {
        return open;
    }
    public boolean isAnimating() {
        return frame != (open ? FRAMES - 1 : 0);
    }
    public boolean isSolid()     {
        return !broken && frame < SOLID_BELOW;
    }

    /** True if this door stops the given rectangle (player/enemy hitbox). */
    public boolean blocks(Rectangle2D r) {
        return isSolid() && bounds.intersects(r);
    }

    /** Player is close enough to use it (reach in pixels around the footprint). */
    public boolean inReach(Rectangle2D player, int reach) {
        if (broken) return false;                              // nothing left to use
        Rectangle zone = new Rectangle(bounds);
        zone.grow(reach, reach);
        return zone.intersects(player);
    }

    /**
     * Open/close on interaction. Refuses to close while something stands in the doorway.
     * @return true if the state changed
     */
    public boolean tryToggle(Rectangle2D player, int reach) {
        if (!inReach(player, reach)) return false;
        if (open && bounds.intersects(player)) return false;   // would trap the player
        open = !open;
        return true;
    }

    /** Force a state (e.g. enemies, scripted events). */
    public void setOpen(boolean open) {
        this.open = open;
    }

    /** Draw in map space. Pass the camera offset (screen = map - camera). */
    public void draw(Graphics2D g, int camX, int camY) {
        if (broken) { drawDebris(g, camX, camY); return; }
        BufferedImage sheet = vertical ? sheetV : sheetH;
        if (sheet == null) {                                   // sprites missing: draw a visible placeholder
            g.setColor(isSolid() ? new Color(110, 80, 50) : new Color(110, 80, 50, 90));
            g.fillRect(bounds.x - camX, bounds.y - camY, bounds.width, bounds.height);
            return;
        }
        int f = (int) Math.round(frame);
        int sx = f * FRAME_SIZE, sy = variant * FRAME_SIZE;
        int cx = bounds.x + bounds.width / 2 - camX;
        int cy = bounds.y + bounds.height / 2 - camY;
        int off = shake > 0 ? (int) Math.round(Math.sin(shake * 90) * 3 * (shake / 0.25)) : 0;   // rattles when hit

        // The closed frame only covers ~92 of its 100 px, which left see-through gaps next to the walls.
        // Stretch along the door's long axis so the closed door's opaque part fills its footprint (+1px overlap).
        Rectangle box = vertical ? closedV : closedH;
        int dx1, dy1, dx2, dy2;
        if (!vertical) {
            double sc = (bounds.width + 2.0) / box.width;
            dx1 = (int) Math.round(bounds.x - 1 - camX - box.x * sc);
            dx2 = (int) Math.round(dx1 + FRAME_SIZE * sc);
            dy1 = cy - FRAME_SIZE / 2 + off;
            dy2 = dy1 + FRAME_SIZE;
        } else {
            double sc = (bounds.height + 2.0) / box.height;
            dy1 = (int) Math.round(bounds.y - 1 - camY - box.y * sc);
            dy2 = (int) Math.round(dy1 + FRAME_SIZE * sc);
            dx1 = cx - FRAME_SIZE / 2 + off;
            dx2 = dx1 + FRAME_SIZE;
        }
        if (flipSwing) {
            if (vertical) { int t = dx1; dx1 = dx2; dx2 = t; }   // mirror left/right
            else          { int t = dy1; dy1 = dy2; dy2 = t; }   // mirror up/down
        }
        g.drawImage(sheet, dx1, dy1, dx2, dy2, sx, sy, sx + FRAME_SIZE, sy + FRAME_SIZE, null);

        int fx = bounds.x - camX, fy = bounds.y - camY;
        if (hp < MAX_HP && frame < 1) {                        // damage: darker wood + cracks
            g.setColor(new Color(0, 0, 0, (MAX_HP - hp) * 40));
            g.fillRect(fx, fy, bounds.width, bounds.height);
            g.setColor(new Color(20, 10, 5, 210));
            java.util.Random r = new java.util.Random(bounds.x * 31L + bounds.y);
            for (int i = 0; i < (MAX_HP - hp) * 3; i++) {
                int px = fx + r.nextInt(bounds.width), py = fy + r.nextInt(bounds.height);
                g.drawLine(px, py, px + r.nextInt(11) - 5, py + r.nextInt(11) - 5);
            }
        }
        if (flash > 0) { g.setColor(new Color(255, 255, 255, 90)); g.fillRect(fx, fy, bounds.width, bounds.height); }
    }

    /** Splinters left on the floor after a door is broken. */
    private void drawDebris(Graphics2D g, int camX, int camY) {
        java.util.Random r = new java.util.Random(bounds.x * 17L + bounds.y);
        g.setColor(new Color(70, 45, 26));
        for (int i = 0; i < 7; i++) {
            int w = 6 + r.nextInt(12), h = 3 + r.nextInt(4);
            g.fillRect(bounds.x - camX + r.nextInt(Math.max(1, bounds.width - w)),
                       bounds.y - camY + r.nextInt(Math.max(1, bounds.height - h)), vertical ? h : w, vertical ? w : h);
        }
    }
}
