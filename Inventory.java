package filecode;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;

/**
 * The Q inventory, laid out like Minecraft's: a panel with a 5 x 4 grid of slots. Items sit in the slots, stacks show a count
 * in the corner, hovering a slot names it, and clicking a slot uses it (a spare battery goes into a dead flashlight).
 *
 * Art: src/assets/ui/inventory_panel.png (the rusty panel; its grid is 5 columns x 4 rows). If it is missing a plain panel is drawn.
 * GamePanel fills the slots every frame it is open (clear(), then add(...)), so this class holds no game state of its own.
 */
public final class Inventory {
    public static final int COLS = 5, ROWS = 4;

    /** One filled slot. */
    public static final class Slot {
        public final BufferedImage icon;
        public final Color fallback;          // used when icon is null
        public final String name, tip;
        public final int count;               // 0 or 1 = no number
        public final double bar;              // 0..1 charge bar under the icon, or -1 for none
        public final Runnable onUse;          // null = nothing happens on click
        public Slot(BufferedImage icon, Color fallback, String name, String tip, int count, double bar, Runnable onUse) {
            this.icon = icon;
            this.fallback = fallback;
            this.name = name;
            this.tip = tip;
            this.count = count;
            this.bar = bar;
            this.onUse = onUse;
        }
    }

    // The grid inside inventory_panel.png (936 x 762 px): cell edges measured from the art.
    // [LESSON: OOP 1 | Encapsulation]
    // Private state; related fields are managed within this class.
    private static final int PW = 936, PH = 762;

    // [LESSON: DSA | 2D array]
    // CELL_X stores indexed int data in nested arrays.
    private static final int[][] CELL_X = {{106, 239}, {259, 392}, {412, 544}, {564, 702}, {721, 841}};

    // [LESSON: DSA | 2D array]
    // CELL_Y stores indexed int data in nested arrays.
    private static final int[][] CELL_Y = {{164, 276}, {296, 405}, {425, 533}, {554, 665}};

    private final BufferedImage panel = load("/assets/ui/inventory_panel.png");

    // [LESSON: DSA | ArrayList]
    // Resizable ordered collection of inventory Slot objects.
    private final List<Slot> slots = new ArrayList<>();
    private boolean open;
    private int hover = -1;
    private int drawX, drawY;
    private double scale = 1;

    public boolean isOpen() {
        return open;
    }
    public void toggle() {
        open = !open;
    }
    public void close() {
        open = false;
    }
    public void clear() {
        slots.clear();
    }

    // [LESSON: OOP 1 | Encapsulation]
    // Controls insertion and enforces the inventory slot limit.
    public void add(Slot s) {
        if (slots.size() < COLS * ROWS) slots.add(s);
    }

    private static BufferedImage load(String path) {
        try (InputStream in = Inventory.class.getResourceAsStream(path)) {
            if (in != null) return ImageIO.read(in);
        } catch (Exception e) { /* fall through */ }
        System.err.println("[Inventory] " + path + " missing (put it in src/assets/ui/); drawing a plain panel");
        return null;
    }

    private int[] cellRect(int index) {                       // x, y, w, h on screen
        int c = index % COLS, r = index / COLS;
        int x = drawX + (int) (CELL_X[c][0] * scale), y = drawY + (int) (CELL_Y[r][0] * scale);
        int w = (int) ((CELL_X[c][1] - CELL_X[c][0]) * scale), h = (int) ((CELL_Y[r][1] - CELL_Y[r][0]) * scale);
        return new int[] {x, y, w, h};
    }

    private void layout(int sw, int sh) {
        scale = Math.min((sh - 90) / (double) PH, (sw - 40) / (double) PW);
        drawX = (int) ((sw - PW * scale) / 2);
        drawY = (int) ((sh - PH * scale) / 2) + 14;
    }

    private int slotAt(int mx, int my, int sw, int sh) {
        layout(sw, sh);
        for (int i = 0; i < COLS * ROWS; i++) {
            // [LESSON: DSA | Array]
            // r stores indexed int data in a fixed-length array.
            int[] r = cellRect(i);
            if (mx >= r[0] && mx < r[0] + r[2] && my >= r[1] && my < r[1] + r[3]) return i;
        }
        return -1;
    }

    public void mouseMoved(int mx, int my, int sw, int sh) {
        if (open) hover = slotAt(mx, my, sw, sh);
    }

    /** Returns true when the click was used by the inventory. */
    public boolean mousePressed(int mx, int my, int sw, int sh) {
        if (!open) return false;
        int i = slotAt(mx, my, sw, sh);
        if (i >= 0 && i < slots.size() && slots.get(i).onUse != null) slots.get(i).onUse.run();
        return true;                                           // the open inventory eats clicks
    }

    public void draw(Graphics2D g, int sw, int sh, int mouseX, int mouseY) {
        if (!open) return;
        layout(sw, sh);
        hover = slotAt(mouseX, mouseY, sw, sh);
        Object aa = g.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        g.setColor(new Color(0, 0, 0, 160));
        g.fillRect(0, 0, sw, sh);

        int pw = (int) (PW * scale), ph = (int) (PH * scale);
        if (panel != null) g.drawImage(panel, drawX, drawY, pw, ph, null);
        else {
            g.setColor(new Color(60, 52, 52));
            g.fillRoundRect(drawX, drawY, pw, ph, 24, 24);
            g.setColor(new Color(20, 16, 16));
            g.setStroke(new BasicStroke(4f));
            for (int i = 0; i < COLS * ROWS; i++) { int[] r = cellRect(i); g.drawRect(r[0], r[1], r[2], r[3]); }
        }
        g.setFont(GameFonts.ui(30));
        g.setColor(new Color(225, 215, 195));
        String title = "INVENTORY";
        g.drawString(title, (sw - g.getFontMetrics().stringWidth(title)) / 2, drawY + (int) (112 * scale));

        for (int i = 0; i < COLS * ROWS; i++) {
            int[] r = cellRect(i);
            if (i == hover) { g.setColor(new Color(255, 255, 255, 40)); g.fillRect(r[0], r[1], r[2], r[3]); }
            if (i >= slots.size()) continue;
            Slot s = slots.get(i);
            int box = Math.min(r[2], r[3]) - (int) (26 * scale);
            int ix = r[0] + (r[2] - box) / 2, iy = r[1] + (r[3] - box) / 2 - (s.bar >= 0 ? (int) (6 * scale) : 0);
            if (s.icon != null) {
                double k = Math.min(box / (double) s.icon.getWidth(), box / (double) s.icon.getHeight());
                int dw = (int) (s.icon.getWidth() * k), dh = (int) (s.icon.getHeight() * k);
                g.drawImage(s.icon, ix + (box - dw) / 2, iy + (box - dh) / 2, dw, dh, null);
            } else {
                g.setColor(s.fallback);
                g.fillRoundRect(ix + box / 6, iy + box / 6, box * 2 / 3, box * 2 / 3, 8, 8);
            }
            if (s.bar >= 0) {                                                  // charge bar
                int bw = r[2] - (int) (36 * scale), bx = r[0] + (r[2] - bw) / 2, by = r[1] + r[3] - (int) (24 * scale), bh = Math.max(5, (int) (9 * scale));
                g.setColor(new Color(0, 0, 0, 200));
                g.fillRect(bx, by, bw, bh);
                g.setColor(s.bar > 0.25 ? new Color(120, 220, 120) : new Color(230, 70, 60));
                g.fillRect(bx, by, (int) (bw * Math.max(0, Math.min(1, s.bar))), bh);
            }
            if (s.count > 1) {                                                 // stack size, bottom right, like Minecraft
                g.setFont(GameFonts.ui(20));
                String n = "" + s.count;
                FontMetrics fm = g.getFontMetrics();
                int nx = r[0] + r[2] - fm.stringWidth(n) - 8, ny = r[1] + r[3] - 8;
                g.setColor(Color.BLACK);
                g.drawString(n, nx + 2, ny + 2);
                g.setColor(Color.WHITE);
                g.drawString(n, nx, ny);
            }
        }

        if (hover >= 0 && hover < slots.size()) {                              // tooltip next to the mouse
            Slot s = slots.get(hover);
            g.setFont(GameFonts.ui(17));
            FontMetrics fm = g.getFontMetrics();
            int tw = Math.max(fm.stringWidth(s.name), s.tip == null ? 0 : fm.stringWidth(s.tip)) + 20, th = s.tip == null ? 32 : 54;
            int tx = Math.min(sw - tw - 6, mouseX + 16), ty = Math.min(sh - th - 6, mouseY + 16);
            g.setColor(new Color(16, 6, 24, 235));
            g.fillRoundRect(tx, ty, tw, th, 8, 8);
            g.setColor(new Color(110, 70, 160));
            g.setStroke(new BasicStroke(2f));
            g.drawRoundRect(tx, ty, tw, th, 8, 8);
            g.setColor(Color.WHITE);
            g.drawString(s.name, tx + 10, ty + 22);
            if (s.tip != null) { g.setColor(new Color(190, 185, 175)); g.drawString(s.tip, tx + 10, ty + 44); }
        }
        g.setFont(GameFonts.ui(15));
        g.setColor(new Color(170, 165, 155));
        String hint = "Click a spare battery to put it in a dead flashlight   -   Q or ESC to close";
        g.drawString(hint, (sw - g.getFontMetrics().stringWidth(hint)) / 2, drawY + ph + 22);
        if (aa != null) g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, aa);
    }
}
