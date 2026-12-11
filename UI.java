package filecode;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.RoundRectangle2D;

/**
 * Everything the player reads that isn't the world:
 *   - the bottom-centre action bar  E / C / SHIFT / F / Q  (each button glows while its key is held)
 *   - the Q inventory panel (Iron Keys)
 *   - short toast messages ("Locked. Requires an Iron Key.", "Found an Iron Key!")
 *   - the quest tracker text: goals change as you go from searching cabinets -> using the key -> finding the portal
 */
public final class UI {
    // [LESSON: OOP 1 | Encapsulation]
    // Private state; related fields are managed within this class.
    private static final int BOX = 44, GAP = 30, PAD = 10, LABEL_H = 20;

    // [LESSON: DSA | Array]
    // LABELS stores indexed String data in a fixed-length array.
    private static final String[] LABELS = {"E", "C", "SHIFT", "F", "Q"};

    // [LESSON: DSA | Array]
    // glow stores indexed float data in a fixed-length array.
    private final float[] glow = new float[5];
    private final Font labelFont = new Font(Font.SANS_SERIF, Font.BOLD, 15);
    private final Font toastFont = new Font(Font.SANS_SERIF, Font.BOLD, 16);
    private long last = System.nanoTime();

    private String toastText;
    private double toastTime;
    private volatile boolean inventoryOpen;

    // ============================================================ quest tracker
    /** Snapshot GamePanel hands over so the tracker can pick the right goal. */
    public static final class Progress {
        public int ironKeys;                       // Iron Keys in the inventory
        public int lockedDoors, unlockedDoors;     // iron doors on the current floor
        public int cabinetsTotal, cabinetsSearched;// cabinets on the current floor
        public String baseObjective = "";          // SystemQuest's own goal (stairs / portal ...)
    }

    /** The goal line, e.g. "Search cabinets for an Iron Key (1/4) - hold E". */
    public String objective(Progress p) {
        if (p.lockedDoors > 0) {
            if (p.ironKeys > 0) return "Use the Iron Key on the iron door";
            if (p.cabinetsSearched < p.cabinetsTotal)
                return "Search cabinets for an Iron Key (" + p.cabinetsSearched + "/" + p.cabinetsTotal + ") - press E";
            return "Find a way past the iron door";
        }
        return p.baseObjective;                    // doors open (or none on this floor): back to finding the portal / stairs
    }

    /** Small grey line under the goal: counters for this floor. Empty if the floor has nothing to track. */
    public String progressLine(Progress p) {
        StringBuilder sb = new StringBuilder();
        if (p.cabinetsTotal > 0) sb.append("Cabinets ").append(p.cabinetsSearched).append('/').append(p.cabinetsTotal);
        int doors = p.lockedDoors + p.unlockedDoors;
        if (doors > 0) sb.append(sb.length() > 0 ? "   " : "").append("Iron doors ").append(p.unlockedDoors).append('/').append(doors);
        if (sb.length() > 0) sb.append("   Iron Keys ").append(p.ironKeys);
        return sb.toString();
    }

    // ============================================================ toast + inventory
    public void toast(String text) {
        toastText = text;
        toastTime = 3.0;
    }

    public void toggleInventory() {
        inventoryOpen = !inventoryOpen;
    }

    // ============================================================ drawing
    public void draw(Graphics2D g2, KeyHandler k, Player p, int panelW, int panelH) {
        long now = System.nanoTime();
        double dt = Math.min(0.1, (now - last) / 1e9);
        last = now;
        if (toastTime > 0) toastTime -= dt;

        // [LESSON: DSA | Array]
        // held stores indexed boolean data in a fixed-length array.
        boolean[] held = {k.interact(), k.crouch(), k.run(), k.flashlight(), k.inventory()};
        float s = (float) Math.min(1, dt * 20);                       // smooth glow in/out
        for (int i = 0; i < 5; i++) {
            float target = held[i] ? 1f : 0f;
            if (i == 3 && p.isFlashlightOn()) target = Math.max(target, 0.5f);
            if (i == 4 && inventoryOpen) target = Math.max(target, 0.5f);
            glow[i] += (target - glow[i]) * s;
        }

        Object aa = g2.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

        int barW = 2 * PAD + 5 * BOX + 4 * GAP, barH = PAD + BOX + 4 + LABEL_H + 8;
        int barX = (panelW - barW) / 2, barY = panelH - barH - 26;

        g2.setPaint(new GradientPaint(barX, barY, new Color(0, 0, 0, 215),
                                      barX + barW, barY + barH, new Color(95, 95, 95, 170)));
        g2.fill(new RoundRectangle2D.Double(barX, barY, barW, barH, 16, 16));

        g2.setFont(labelFont);
        FontMetrics fm = g2.getFontMetrics();
        for (int i = 0; i < 5; i++) {
            int bx = barX + PAD + 4 + i * (BOX + GAP), by = barY + PAD;
            float gl = Math.max(0f, Math.min(1f, glow[i]));

            if (gl > 0.02f) {                                          // halo
                for (int h = 4; h >= 1; h--) {
                    g2.setColor(new Color(255, 214, 64, Math.min(255, (int) (90 * gl / h))));
                    g2.fill(new RoundRectangle2D.Double(bx - h * 3, by - h * 3, BOX + h * 6, BOX + h * 6, 12 + h * 3, 12 + h * 3));
                }
            }
            g2.setColor(lerp(Color.WHITE, new Color(255, 238, 140), gl));
            g2.fill(new RoundRectangle2D.Double(bx, by, BOX, BOX, 11, 11));
            if (gl > 0.02f) {
                g2.setStroke(new BasicStroke(2.5f));
                g2.setColor(new Color(255, 225, 80, (int) (255 * gl)));
                g2.draw(new RoundRectangle2D.Double(bx, by, BOX, BOX, 11, 11));
            }

            icon(g2, i, bx, by);

            g2.setColor(lerp(Color.WHITE, new Color(255, 224, 90), gl));
            g2.drawString(LABELS[i], bx + (BOX - fm.stringWidth(LABELS[i])) / 2, by + BOX + LABEL_H - 2);
        }

        if (inventoryOpen) drawInventory(g2, p, panelW, barY);
        if (toastTime > 0 && toastText != null) drawToast(g2, panelW);
        if (aa != null) g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, aa);
    }

    private void drawToast(Graphics2D g2, int panelW) {
        g2.setFont(toastFont);
        FontMetrics fm = g2.getFontMetrics();
        int w = fm.stringWidth(toastText) + 36, x = (panelW - w) / 2, y = 24;
        float a = (float) Math.max(0, Math.min(1, toastTime / 0.5));          // fade out over the last half second
        g2.setColor(new Color(0, 0, 0, (int) (200 * a)));
        g2.fill(new RoundRectangle2D.Double(x, y, w, 34, 12, 12));
        g2.setColor(new Color(255, 225, 120, (int) (230 * a)));
        g2.setStroke(new BasicStroke(1.5f));
        g2.draw(new RoundRectangle2D.Double(x, y, w, 34, 12, 12));
        g2.setColor(new Color(255, 248, 225, (int) (255 * a)));
        g2.drawString(toastText, x + 18, y + 23);
    }

    private void drawInventory(Graphics2D g2, Player p, int panelW, int barY) {
        int w = 290, h = 92, x = (panelW - w) / 2, y = barY - h - 12;
        g2.setColor(new Color(0, 0, 0, 205));
        g2.fill(new RoundRectangle2D.Double(x, y, w, h, 14, 14));
        g2.setColor(new Color(255, 225, 120, 200));
        g2.setStroke(new BasicStroke(1.5f));
        g2.draw(new RoundRectangle2D.Double(x, y, w, h, 14, 14));
        g2.setFont(labelFont);
        g2.setColor(new Color(255, 235, 170));
        g2.drawString("INVENTORY  (Q to close)", x + 16, y + 26);
        int keys = p.getIronKeys();
        if (keys > 0) {
            keyIcon(g2, x + 18, y + 48);
            g2.setColor(Color.WHITE);
            g2.drawString("Iron Key  x" + keys, x + 62, y + 60);
        } else {
            g2.setColor(new Color(170, 165, 150));
            g2.drawString("Nothing yet - search the cabinets", x + 16, y + 62);
        }
    }

    private void keyIcon(Graphics2D g, int x, int y) {
        g.setColor(new Color(196, 202, 210));
        g.fillOval(x, y, 14, 14);
        g.setColor(new Color(30, 34, 40));
        g.fillOval(x + 4, y + 4, 6, 6);
        g.setColor(new Color(196, 202, 210));
        g.fillRect(x + 12, y + 5, 22, 4);
        g.fillRect(x + 26, y + 9, 3, 6);
        g.fillRect(x + 31, y + 9, 3, 5);
    }

    private static Color lerp(Color a, Color b, float t) {
        return new Color((int) (a.getRed() + (b.getRed() - a.getRed()) * t),
                         (int) (a.getGreen() + (b.getGreen() - a.getGreen()) * t),
                         (int) (a.getBlue() + (b.getBlue() - a.getBlue()) * t));
    }

    // ---------- vector icons (coordinates are 0..1 inside the box) ----------
    private void ln(Graphics2D g, int bx, int by, double x1, double y1, double x2, double y2) {
        g.draw(new Line2D.Double(bx + x1 * BOX, by + y1 * BOX, bx + x2 * BOX, by + y2 * BOX));
    }

    private void dot(Graphics2D g, int bx, int by, double cx, double cy, double r) {
        g.fill(new Ellipse2D.Double(bx + (cx - r) * BOX, by + (cy - r) * BOX, 2 * r * BOX, 2 * r * BOX));
    }

    private void rr(Graphics2D g, int bx, int by, double x, double y, double w, double h, double arc, boolean fill) {
        RoundRectangle2D r = new RoundRectangle2D.Double(bx + x * BOX, by + y * BOX, w * BOX, h * BOX, arc * BOX, arc * BOX);
        if (fill) g.fill(r); else g.draw(r);
    }

    private void icon(Graphics2D g, int idx, int bx, int by) {
        g.setColor(Color.BLACK);
        g.setStroke(new BasicStroke(BOX * 0.075f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        switch (idx) {
            case 0: // hand / interact
                rr(g, bx, by, 0.30, 0.45, 0.40, 0.33, 0.14, false);
                ln(g, bx, by, 0.36, 0.45, 0.36, 0.22);
                ln(g, bx, by, 0.45, 0.45, 0.45, 0.15);
                ln(g, bx, by, 0.55, 0.45, 0.55, 0.15);
                ln(g, bx, by, 0.64, 0.45, 0.64, 0.22);
                ln(g, bx, by, 0.30, 0.62, 0.18, 0.48);
                break;
            case 1: // crouching stickman
                dot(g, bx, by, 0.70, 0.28, 0.09);
                ln(g, bx, by, 0.62, 0.40, 0.38, 0.58);
                ln(g, bx, by, 0.58, 0.44, 0.64, 0.72);
                ln(g, bx, by, 0.38, 0.58, 0.34, 0.72);
                ln(g, bx, by, 0.34, 0.72, 0.18, 0.72);
                break;
            case 2: // running stickman
                dot(g, bx, by, 0.62, 0.20, 0.08);
                ln(g, bx, by, 0.57, 0.31, 0.46, 0.56);
                ln(g, bx, by, 0.54, 0.36, 0.67, 0.44);
                ln(g, bx, by, 0.67, 0.44, 0.78, 0.38);
                ln(g, bx, by, 0.54, 0.36, 0.42, 0.40);
                ln(g, bx, by, 0.42, 0.40, 0.34, 0.50);
                ln(g, bx, by, 0.46, 0.56, 0.62, 0.64);
                ln(g, bx, by, 0.62, 0.64, 0.60, 0.82);
                ln(g, bx, by, 0.46, 0.56, 0.36, 0.70);
                ln(g, bx, by, 0.36, 0.70, 0.22, 0.66);
                g.setStroke(new BasicStroke(BOX * 0.04f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                ln(g, bx, by, 0.08, 0.30, 0.24, 0.30);
                ln(g, bx, by, 0.10, 0.44, 0.22, 0.44);
                break;
            case 3: // flashlight
                rr(g, bx, by, 0.35, 0.17, 0.30, 0.12, 0.04, true);
                rr(g, bx, by, 0.40, 0.31, 0.20, 0.52, 0.06, true);
                g.setColor(Color.WHITE);
                rr(g, bx, by, 0.47, 0.42, 0.06, 0.16, 0.03, true);
                break;
            default: // backpack / inventory
                rr(g, bx, by, 0.28, 0.28, 0.44, 0.52, 0.16, true);
                rr(g, bx, by, 0.22, 0.52, 0.09, 0.22, 0.04, true);
                rr(g, bx, by, 0.69, 0.52, 0.09, 0.22, 0.04, true);
                rr(g, bx, by, 0.40, 0.16, 0.20, 0.16, 0.08, false);
                g.setColor(Color.WHITE);
                g.setStroke(new BasicStroke(BOX * 0.04f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                rr(g, bx, by, 0.37, 0.52, 0.26, 0.20, 0.05, false);
                ln(g, bx, by, 0.36, 0.40, 0.64, 0.40);
        }
    }
}
