package filecode;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.function.Consumer;
import javax.imageio.ImageIO;

/**
 * The pause screen: scratched grunge background with a pile of skulls, the PHANTASM title and six buttons
 * (two columns of three). It draws itself and handles keys/mouse, then tells the game what was chosen through the
 * Consumer you give it. It does not change the game itself, so you decide what each Action does (see main / GamePanel).
 *
 *   Resume            Controls Guide
 *   Unstuck / Reset   Select Character
 *   Menu              Storyline (locked until the game is finished)
 *
 * Art (src/assets/ui/): pause_bg.png, btn_pause.png, btn_pause_hover.png, title.png
 */
public final class PauseMenu {
    public enum Action { RESUME, CONTROLS, UNSTUCK, SELECT_CHARACTER, MENU, STORYLINE }

    // grid order: row by row, left column then right column
    // [LESSON: OOP 1 | Encapsulation]
    // Private state; related fields are managed within this class.
    // [LESSON: DSA | Array]
    // ORDER stores indexed Action data in a fixed-length array.
    private static final Action[] ORDER = {Action.RESUME, Action.CONTROLS, Action.UNSTUCK, Action.SELECT_CHARACTER, Action.MENU, Action.STORYLINE};

    // [LESSON: DSA | Array]
    // LABEL stores indexed String data in a fixed-length array.
    private static final String[] LABEL = {"Resume", "Controls Guide", "Unstuck / Reset", "Select Character", "Menu", "Storyline"};
    // layout in a 1000 x 650 design space (scaled to whatever size is drawn)
    private static final int DW = 1000, DH = 650, BW = 333, BH = 86, COL0 = 100, COL1 = 536, ROW0 = 215, ROW_STEP = 102;

    private final Consumer<Action> onAction;
    private final BufferedImage bg = load("/assets/ui/pause_bg.png"), btn = load("/assets/ui/btn_pause.png"),
            btnHover = load("/assets/ui/btn_pause_hover.png"), title = load("/assets/ui/title.png");
    private final Font labelFont = GameFonts.ui(30), smallFont = GameFonts.ui(15),
            guideFont = GameFonts.ui(19), guideHead = GameFonts.ui(34);
    private int selected, hover = -1;
    private boolean storylineUnlocked, showGuide;
    private final Manual manual = new Manual();                 // pictures + purpose of every material, under the controls

    public PauseMenu(Consumer<Action> onAction) {
        this.onAction = onAction;
    }

    /** The Storyline button stays locked until you call this with true (e.g. after the game was finished). */
    public void setStorylineUnlocked(boolean unlocked) {
        this.storylineUnlocked = unlocked;
    }

    /** Call when the pause screen opens: starts on Resume with the guide closed. */
    public void open() {
        selected = 0;
        hover = -1;
        showGuide = false;
        manual.reset();
    }

    /** Mouse wheel while the controls guide is open (positive = down). */
    /** Furthest chapter reached and the chapter of the current map (the manual has a tab for each, locked until reached). */
    public void setChapter(int reached, int current) {
        manual.setProgress(reached, current);
    }

    public void scroll(int notches) {
        if (showGuide) manual.scroll(notches * 46);
    }

    // ------------------------------------------------------------------ input (return true when the event was used)
    public boolean keyPressed(int code) {
        if (showGuide) {
            if (code == KeyEvent.VK_ESCAPE || code == KeyEvent.VK_ENTER || code == KeyEvent.VK_SPACE) showGuide = false;
            else if (code == KeyEvent.VK_DOWN || code == KeyEvent.VK_S) manual.scroll(46);
            else if (code == KeyEvent.VK_UP || code == KeyEvent.VK_W) manual.scroll(-46);
            else if (code == KeyEvent.VK_LEFT || code == KeyEvent.VK_A) manual.changeTab(-1);
            else if (code == KeyEvent.VK_RIGHT || code == KeyEvent.VK_D) manual.changeTab(1);
            return true;
        }
        int col = selected % 2, row = selected / 2;
        switch (code) {
            case KeyEvent.VK_LEFT: case KeyEvent.VK_A: col = 0; break;
            case KeyEvent.VK_RIGHT: case KeyEvent.VK_D: col = 1; break;
            case KeyEvent.VK_UP: case KeyEvent.VK_W: row = (row + 2) % 3; break;
            case KeyEvent.VK_DOWN: case KeyEvent.VK_S: row = (row + 1) % 3; break;
            case KeyEvent.VK_ENTER: case KeyEvent.VK_SPACE: activate(selected); return true;
            default: return false;
        }
        selected = row * 2 + col;
        return true;
    }

    public void mouseMoved(int x, int y, int w, int h) {
        hover = indexAt(x, y, w, h);
        if (hover >= 0) selected = hover;
    }

    public boolean mousePressed(int x, int y, int w, int h) {
        if (showGuide) {                                              // a click outside the panel closes it
            if (manual.click(x, y)) return true;
            if (x < w * 0.09 || x > w * 0.91 || y < h * 0.04 || y > h * 0.96) showGuide = false;
            return true;
        }
        int i = indexAt(x, y, w, h);
        if (i < 0) return false;
        selected = i;
        activate(i);
        return true;
    }

    private void activate(int i) {
        Action a = ORDER[i];
        if (a == Action.STORYLINE && !storylineUnlocked) return;     // locked
        if (a == Action.CONTROLS) { showGuide = true; return; }       // handled here: shows the controls guide
        onAction.accept(a);
    }

    private Rectangle cell(int i, int w, int h) {
        double sx = w / (double) DW, sy = h / (double) DH;
        int col = i % 2, row = i / 2;
        return new Rectangle((int) ((col == 0 ? COL0 : COL1) * sx), (int) ((ROW0 + row * ROW_STEP) * sy), (int) (BW * sx), (int) (BH * sy));
    }

    private int indexAt(int x, int y, int w, int h) {
        if (showGuide) return -1;
        for (int i = 0; i < ORDER.length; i++) if (cell(i, w, h).contains(x, y)) return i;
        return -1;
    }

    // ------------------------------------------------------------------ drawing
    public void draw(Graphics2D g, int w, int h) {
        Object aa = g.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        if (bg != null) g.drawImage(bg, 0, 0, w, h, null);
        else { g.setColor(new Color(14, 13, 12)); g.fillRect(0, 0, w, h); }
        SmokeOverlay.draw(g, w, h, 0.5f);                            // drifting smoke over the grunge, under the title and buttons
        if (title != null) {
            int tw = (int) (w * 0.40), th = tw * title.getHeight() / title.getWidth();
            g.drawImage(title, (w - tw) / 2, (int) (h * 0.03), tw, th, null);
        } else {
            g.setFont(GameFonts.ui(64));
            g.setColor(new Color(200, 30, 30));
            String s = "PHANTASM";
            g.drawString(s, (w - g.getFontMetrics().stringWidth(s)) / 2, (int) (h * 0.17));
        }
        for (int i = 0; i < ORDER.length; i++) drawButton(g, i, cell(i, w, h), w, h);
        if (showGuide) drawGuide(g, w, h);
        if (aa != null) g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, aa);
    }

    private void drawButton(Graphics2D g, int i, Rectangle r, int w, int h) {
        boolean locked = ORDER[i] == Action.STORYLINE && !storylineUnlocked;
        boolean hot = i == selected && !locked;
        BufferedImage img = hot && btnHover != null ? btnHover : btn;
        if (img != null) g.drawImage(img, r.x, r.y, r.width, r.height, null);
        else { g.setColor(hot ? new Color(220, 190, 190) : Color.WHITE); g.fillRect(r.x, r.y, r.width, r.height); }
        if (locked) { g.setColor(new Color(0, 0, 0, 130)); g.fillRect(r.x, r.y, r.width, r.height); }
        if (hot) { g.setColor(new Color(200, 40, 30)); g.setStroke(new BasicStroke(3f)); g.drawRect(r.x, r.y, r.width, r.height); }
        g.setColor(locked ? new Color(40, 40, 40) : Color.BLACK);
        g.setFont(labelFont.deriveFont(labelFont.getSize2D() * w / DW));
        FontMetrics fm = g.getFontMetrics();
        String text = LABEL[i];
        int cy = r.y + r.height / 2;
        if (locked) {                                               // two lines: name + how to unlock
            g.drawString(text, r.x + (r.width - fm.stringWidth(text)) / 2, cy - 2);
            g.setFont(smallFont.deriveFont(smallFont.getSize2D() * w / DW));
            FontMetrics f2 = g.getFontMetrics();
            String s2 = "(unlocks when you finish the game)";
            g.drawString(s2, r.x + (r.width - f2.stringWidth(s2)) / 2, cy + f2.getAscent() + 4);
        } else {
            g.drawString(text, r.x + (r.width - fm.stringWidth(text)) / 2, cy + fm.getAscent() / 2 - 4);
        }
    }

    private void drawGuide(Graphics2D g, int w, int h) {
        g.setColor(new Color(0, 0, 0, 225));
        g.fillRect(0, 0, w, h);
        int pw = (int) (w * 0.82), ph = (int) (h * 0.92), px = (w - pw) / 2, py = (h - ph) / 2;
        g.setColor(new Color(20, 18, 17));
        g.fillRoundRect(px, py, pw, ph, 18, 18);
        g.setColor(new Color(190, 190, 190));
        g.setStroke(new BasicStroke(3f));
        g.drawRoundRect(px, py, pw, ph, 18, 18);
        g.setFont(guideHead);
        g.setColor(new Color(225, 40, 40));
        String t = "CONTROLS";
        g.drawString(t, px + (pw - g.getFontMetrics().stringWidth(t)) / 2, py + 44);

        // [LESSON: DSA | 2D array]
        // rows stores indexed String data in nested arrays.
        String[][] rows = {{"W A S D", "move"}, {"SHIFT", "run (loud, tires you out)"}, {"C", "crouch (quiet)"}, {"E", "open / search / use"},
                {"F", "flashlight on / off"}, {"Q", "backpack"}, {"MOUSE", "aim the flashlight"},
                {"B", "notebook (library)"}, {"M", "show / hide the map"}, {"H / L", "darkness on / off"}};
        g.setFont(GameFonts.text(15));
        int colW = (pw - 60) / 2, rowY = py + 78;
        for (int i = 0; i < rows.length; i++) {
            int cx = px + 30 + (i / 6) * colW, cy = rowY + (i % 6) * 24;
            g.setColor(new Color(255, 226, 120));
            g.drawString(rows[i][0], cx, cy);
            g.setColor(new Color(225, 225, 225));
            g.drawString(rows[i][1], cx + 105, cy);
        }
        int divY = rowY + 6 * 24 + 2;
        g.setColor(new Color(190, 190, 190, 90));
        g.drawLine(px + 24, divY, px + pw - 24, divY);
        g.setFont(guideHead.deriveFont(guideHead.getSize2D() * 0.8f));
        g.setColor(new Color(225, 40, 40));
        String m = "FIELD MANUAL";
        g.drawString(m, px + 30, divY + 34);
        g.setFont(GameFonts.text(13));
        g.setColor(new Color(150, 150, 150));
        String sc = "scroll: wheel or W / S    chapters: click or A / D";
        g.drawString(sc, px + pw - 30 - g.getFontMetrics().stringWidth(sc), divY + 32);
        manual.draw(g, px + 24, divY + 46, pw - 48, ph - (divY - py) - 46 - 34);
        g.setColor(new Color(160, 160, 160));
        g.setFont(GameFonts.text(13));
        String f = "ESC / ENTER to close";
        g.drawString(f, px + (pw - g.getFontMetrics().stringWidth(f)) / 2, py + ph - 12);
    }

    private static BufferedImage load(String path) {
        try (InputStream in = PauseMenu.class.getResourceAsStream(path)) {
            if (in == null) { System.err.println("[PauseMenu] Missing " + path + " (put it in src" + path + ")"); return null; }
            return ImageIO.read(in);
        } catch (IOException e) {
            return null;
        }
    }
}
