package filecode;

import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import javax.imageio.ImageIO;

/**
 * A locked Iron Door that needs an Iron Key. It EXTENDS WoodenDoor, so it fits everywhere the game already
 * keeps doors: GameMap.getDoors() (List<WoodenDoor>), CollisionMap.setDoors()/addDoors(), door collision,
 * monster path finding, drawing - the iron door is simply a door that can't be opened without its key
 * and that a monster can never break (isBreakable() == false, so its path finder routes around it).
 *
 * Art: iron_door_h.png / iron_door_v.png in src/assets/maps/ - 7 frames per row (frame 0 = closed ... 6 = open),
 * 2 rows, any cell size (the cell is width/7 x height/2). Row 0 is used. The closed frame is stretched along the
 * doorway so it fills the opening wall to wall, exactly like WoodenDoor does.
 *
 * Same constructor and public methods as the old stand-alone Door: new Door(col, row, vertical, spanTiles, locked, flipSwing),
 * interact(...), getPrompt(...), isLocked(), isOpen(), update(...), draw(g, camX, camY).
 */
// [LESSON: OOP 2 | Inheritance]
// Reuses accessible behavior from WoodenDoor; this class specializes that parent type.
public class IronDoor extends WoodenDoor {
    public enum State { LOCKED, UNLOCKED, BLOCKED }

    // [LESSON: OOP 1 | Encapsulation]
    // Private state; related fields are managed within this class.
    private static final int IRON_FRAMES = WoodenDoor.FRAMES;
    private static BufferedImage sheetH, sheetV;
    private static Rectangle closedH, closedV;            // opaque box of the closed frame inside its cell
    private static int cellWH, cellHH, cellWV, cellHV;

    private boolean locked;
    private double anim;                                  // 0..6 swing position, mirrors WoodenDoor's own frame counter

    public IronDoor(int col, int row, boolean vertical, int spanTiles, boolean locked, boolean flipSwing) {
        super(col * GameMap.TILE, row * GameMap.TILE,
              vertical ? GameMap.TILE : spanTiles * GameMap.TILE,
              vertical ? spanTiles * GameMap.TILE : GameMap.TILE,
              vertical, false, 0, flipSwing);
        ensureIronSprites();
        this.locked = locked;
    }

    // ------------------------------------------------------------------ sprites
    /** Loads the iron door sheets once. Safe to call repeatedly. */
    public static synchronized void ensureIronSprites() {
        if (sheetH != null && sheetV != null) return;

        // [LESSON: DSA | Array]
        // dirs stores indexed String data in a fixed-length array.
        String[] dirs = {"/assets/maps/", "/assets/", "/maps/", "/"};
        for (String dir : dirs) {
            try {
                sheetH = read(dir + "iron_door_h.png");
                sheetV = read(dir + "iron_door_v.png");
                cellWH = sheetH.getWidth() / IRON_FRAMES;
                cellHH = sheetH.getHeight() / 2;
                cellWV = sheetV.getWidth() / IRON_FRAMES;
                cellHV = sheetV.getHeight() / 2;
                closedH = opaqueBox(sheetH, cellWH, cellHH);
                closedV = opaqueBox(sheetV, cellWV, cellHV);
                return;
            } catch (IOException e) { /* try the next folder */ }
        }
        sheetH = sheetV = null;
        System.err.println("[Door] iron_door_h.png / iron_door_v.png not found - put them in src/assets/maps/ (drawing a plain steel box instead)");
    }

    private static BufferedImage read(String path) throws IOException {
        try (InputStream in = IronDoor.class.getResourceAsStream(path)) {
            if (in == null) throw new IOException("not found: " + path);
            return ImageIO.read(in);
        }
    }

    private static Rectangle opaqueBox(BufferedImage s, int cw, int ch) {
        int x0 = cw, y0 = ch, x1 = -1, y1 = -1;
        for (int y = 0; y < Math.min(ch, s.getHeight()); y++)
            for (int x = 0; x < Math.min(cw, s.getWidth()); x++)
                if ((s.getRGB(x, y) >>> 24) > 16) { x0 = Math.min(x0, x); y0 = Math.min(y0, y); x1 = Math.max(x1, x); y1 = Math.max(y1, y); }
        return x1 < 0 ? new Rectangle(0, 0, cw, ch) : new Rectangle(x0, y0, x1 - x0 + 1, y1 - y0 + 1);
    }

    // ------------------------------------------------------------------ rules
    public boolean isLocked() {
        return locked;
    }

    /** Locked iron doors are never breakable: monsters can't get through, their path finder goes around. */
    // [LESSON: OOP 3 | Polymorphism]
    // Overrides inherited behavior.
    @Override public boolean isBreakable() {
        return false;
    }

    /** Monster hits do nothing to iron. */
    @Override public boolean hit() {
        return false;
    }

    /** The plain E-key toggle must not open a locked door. */
    @Override public boolean tryToggle(Rectangle2D player, int reach) {
        if (locked) return false;
        return super.tryToggle(player, reach);
    }

    /**
     * Player presses E. With the key a locked door unlocks and swings open; without it nothing happens and the
     * caller shows "Locked. Requires an Iron Key.". An unlocked door then opens/closes like a normal door.
     */
    public State interact(Rectangle2D playerBox, int reach, boolean hasKey) {
        if (!inReach(playerBox, reach)) return State.BLOCKED;
        if (locked) {
            if (hasKey) { locked = false; setOpen(true); return State.UNLOCKED; }
            return State.LOCKED;
        }
        super.tryToggle(playerBox, reach);
        return State.UNLOCKED;
    }

    public String getPrompt(boolean hasKey) {
        if (locked) return hasKey ? "Unlock iron door [E]" : "Locked (Requires Iron Key)";
        return isOpen() ? "Close iron door [E]" : "Open iron door [E]";
    }

    @Override public void update(double dt) {
        super.update(dt);                                 // keeps WoodenDoor's frame / solidity in step
        double target = isOpen() ? IRON_FRAMES - 1 : 0;
        if (anim < target) anim = Math.min(target, anim + WoodenDoor.FRAMES_PER_SECOND * dt);
        else if (anim > target) anim = Math.max(target, anim - WoodenDoor.FRAMES_PER_SECOND * dt);
    }

    // ------------------------------------------------------------------ drawing
    /** Same contract as WoodenDoor.draw: (camX, camY) are subtracted; GameMap passes 0,0 because g is already translated. */
    @Override public void draw(Graphics2D g, int camX, int camY) {
        BufferedImage sheet = vertical ? sheetV : sheetH;
        if (sheet == null) {                              // sprites missing: visible steel placeholder
            g.setColor(isSolid() ? new java.awt.Color(120, 128, 140) : new java.awt.Color(120, 128, 140, 90));
            g.fillRect(bounds.x - camX, bounds.y - camY, bounds.width, bounds.height);
            return;
        }
        int fw = vertical ? cellWV : cellWH, fh = vertical ? cellHV : cellHH;
        Rectangle box = vertical ? closedV : closedH;
        int f = Math.max(0, Math.min(IRON_FRAMES - 1, (int) Math.round(anim)));
        int sx = f * fw, sy = 0;

        double x1, y1, x2, y2;
        if (!vertical) {
            double sc = (bounds.width + 2.0) / box.width;                    // closed bar fills the doorway (+1px overlap each side)
            double cy = bounds.y + bounds.height / 2.0 - camY;               // the bar stays centred on the doorway
            double bc = box.y + box.height / 2.0;
            x1 = bounds.x - 1 - camX - box.x * sc;
            x2 = x1 + fw * sc;
            if (!flipSwing) { y1 = cy - bc * sc;           y2 = cy + (fh - bc) * sc; }
            else            { y1 = cy + bc * sc;           y2 = cy - (fh - bc) * sc; }   // leaves swing the other way
        } else {
            double sc = (bounds.height + 2.0) / box.height;
            double cx = bounds.x + bounds.width / 2.0 - camX;
            double bc = box.x + box.width / 2.0;
            y1 = bounds.y - 1 - camY - box.y * sc;
            y2 = y1 + fh * sc;
            if (!flipSwing) { x1 = cx - bc * sc;           x2 = cx + (fw - bc) * sc; }
            else            { x1 = cx + bc * sc;           x2 = cx - (fw - bc) * sc; }
        }
        g.drawImage(sheet, (int) Math.round(x1), (int) Math.round(y1), (int) Math.round(x2), (int) Math.round(y2),
                sx, sy, sx + fw, sy + fh, null);
    }
}
