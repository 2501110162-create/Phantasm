package filecode;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Composite;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.function.Consumer;
import javax.imageio.ImageIO;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

/**
 * The first two screens of the game: the TITLE screen and the CHARACTER SELECT screen (Boy or Girl).
 * It is its own JPanel; main swaps it with GamePanel. When the player confirms, it calls the
 * Consumer it was given with the chosen Survivor.
 */
@SuppressWarnings({"serial", "this-escape"})

// [LESSON: OOP 2 | Inheritance]
// Reuses accessible behavior from JPanel; this class specializes that parent type.
public class PlayerSelectPanel extends JPanel {
    private enum Screen { TITLE, SELECT, CREDITS }

    public static final int W = 1000, H = 650;

    // [LESSON: OOP 1 | Encapsulation]
    // Private state; related fields are managed within this class.
    private final Consumer<Player.Survivor> onChosen;

    // [LESSON: DSA | Array]
    // previews stores indexed Animation data in a fixed-length array.
    private final Animation[] previews = new Animation[Player.Survivor.values().length];
    private final Font titleFont = GameFonts.ui(64);
    private final Font bigFont = GameFonts.ui(30);
    private final Font normalFont = GameFonts.ui(16);
    private final Font smallFont = GameFonts.ui(13);
    private final Timer timer;
    private Screen screen = Screen.TITLE;
    private int selected = 0;
    private double clock;

    // title menu (START / CONTINUE / CREDITS). Art lives in src/assets/ui/.
    // [LESSON: DSA | Array]
    // TITLE_ITEMS stores indexed String data in a fixed-length array.
    private static final String[] TITLE_ITEMS = {"START", "CONTINUE", "CREDITS"};
    /** Edit these lines for your credits screen. A line starting with "- " is drawn as normal text, the others as headings. */
    // [LESSON: DSA | Array]
    // CREDITS_LINES stores indexed String data in a fixed-length array.
    private static final String[] CREDITS_LINES = {
        "Game design and programming", "- (your names here)", "",
        "Music", "- Wandering Wind - SoundReality", "",
        "Art", "- Indoor furniture: Jana Ochse / 2D!PIXX (CC BY 4.0)", "- Castle, zombie and top-down tilesets by their authors", "",
        "Thank you for playing"};
    private final BufferedImage menuBg = loadImage("/assets/ui/menu_bg.png"), selectBg = loadImage("/assets/ui/pause_bg.png"), titleImg = loadImage("/assets/ui/title.png"),
            btnMenu = loadImage("/assets/ui/btn_menu.png"), btnMenuOff = loadImage("/assets/ui/btn_menu_disabled.png");
    private final Font menuFont = GameFonts.ui(50);
    private int titleSel = 0;
    private Runnable onContinue;          // null = the CONTINUE button is greyed out

    /** Give CONTINUE something to do (load a save). While this is not set the button stays greyed out. */
    public void setOnContinue(Runnable r) {
        this.onContinue = r;
    }

    /** Jump straight to the Boy/Girl screen (used by the pause menu's "Select Character"). */
    public void showCharacterSelect() {
        screen = Screen.SELECT;
    }

    private Rectangle titleButton(int i) {
        int bw = 376, bh = 108;
        return new Rectangle((W - bw) / 2, 205 + i * (bh + 24), bw, bh);
    }
    private boolean titleEnabled(int i) {
        return i != 1 || onContinue != null;
    }
    private int titleIndexAt(java.awt.Point p) {
        for (int i = 0; i < TITLE_ITEMS.length; i++) if (titleButton(i).contains(p)) return i;
        return -1;
    }
    private void activateTitle(int i) {
        if (!titleEnabled(i)) return;
        if (i == 0) screen = Screen.SELECT;
        else if (i == 1) onContinue.run();
        else screen = Screen.CREDITS;
    }
    private static BufferedImage loadImage(String path) {
        try (InputStream in = PlayerSelectPanel.class.getResourceAsStream(path)) {
            if (in == null) { System.err.println("[PlayerSelectPanel] Missing " + path + " (put it in src" + path + ")"); return null; }
            return ImageIO.read(in);
        } catch (IOException e) {
            return null;
        }
    }

    // card geometry (shared by drawing and mouse hit-testing)
    private static final int CARD_W = 230, CARD_H = 330, CARD_Y = 130;
    private final Rectangle backBtn = new Rectangle(24, 24, 100, 34);
    private boolean hoverBack;

    /**
     * The boy's atlas cell is a little wider than he is, so a sliver of the NEXT sprite showed at the edge of the preview.
     * This keeps only the first sprite of each frame: the first run of opaque columns (gaps up to 8px are part of the body),
     * the same crop for every frame so the idle animation does not jitter.
     */
    private static BufferedImage[] isolateFirstSprite(BufferedImage[] frames) {
        int lo = Integer.MAX_VALUE, hi = -1;
        for (BufferedImage f : frames) {
            int w = f.getWidth(), h = f.getHeight();

            // [LESSON: DSA | Array]
            // solid stores indexed boolean data in a fixed-length array.
            boolean[] solid = new boolean[w];
            for (int x = 0; x < w; x++)
                for (int y = 0; y < h && !solid[x]; y++) solid[x] = (f.getRGB(x, y) >>> 24) > 16;
            int x = 0;
            while (x < w && !solid[x]) x++;
            if (x >= w) continue;
            int start = x, end = x, gap = 0;
            for (; x < w; x++) {
                if (solid[x]) { end = x; gap = 0; }
                else if (++gap > 8) break;
            }
            lo = Math.min(lo, start);
            hi = Math.max(hi, end);
        }
        if (hi < lo) return frames;

        // [LESSON: DSA | Array]
        // out stores indexed BufferedImage data in a fixed-length array.
        BufferedImage[] out = new BufferedImage[frames.length];
        for (int i = 0; i < frames.length; i++)
            out[i] = frames[i].getSubimage(lo, 0, Math.min(hi - lo + 1, frames[i].getWidth() - lo), frames[i].getHeight());
        return out;
    }

    private Rectangle cardBounds(int i) {
        int cx = W / 4 + i * (W / 2);
        return new Rectangle(cx - CARD_W / 2, CARD_Y, CARD_W, CARD_H);
    }

    public PlayerSelectPanel(Consumer<Player.Survivor> onChosen) {
        this.onChosen = onChosen;
        setPreferredSize(new Dimension(W, H));
        setBackground(Color.BLACK);
        setFocusable(true);
        for (Player.Survivor s : Player.Survivor.values()) {
            // exactly what Player does for "idle, facing the camera": atlas row = action * 4 + 0 (front), not the Direction's ordinal
            int row = Player.Action.IDLE.ordinal() * 4;

            // [LESSON: DSA | Array]
            // frames stores indexed BufferedImage data in a fixed-length array.
            BufferedImage[] frames = Animation.sliceRow(s.getAtlasPath(), row, s.frameCount(Player.Action.IDLE, Entity.Direction.DOWN), false);
            previews[s.ordinal()] = new Animation(isolateFirstSprite(frames), 0.33, true);
        }
        addKeyListener(new KeyAdapter() {
            // [LESSON: OOP 3 | Polymorphism]
            // Overrides inherited behavior.
            @Override public void keyPressed(KeyEvent e) {
                handleKey(e.getKeyCode());
            }
        });
        MouseAdapter mouse = new MouseAdapter() {
            @Override public void mouseMoved(MouseEvent e) {
                if (screen == Screen.TITLE) {
                    int i = titleIndexAt(pt(e));
                    if (i >= 0 && titleEnabled(i)) titleSel = i;
                    setCursor(i >= 0 && titleEnabled(i) ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR) : Cursor.getDefaultCursor());
                    return;
                }
                if (screen != Screen.SELECT) { hoverBack = false; setCursor(Cursor.getDefaultCursor()); return; }
                hoverBack = backBtn.contains(pt(e));
                boolean overCard = false;
                for (int i = 0; i < previews.length; i++) {
                    if (cardBounds(i).contains(pt(e))) { selected = i; overCard = true; }   // hover highlights the card
                }
                setCursor(overCard || hoverBack ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR) : Cursor.getDefaultCursor());
            }
            @Override public void mousePressed(MouseEvent e) {
                requestFocusInWindow();
                if (!SwingUtilities.isLeftMouseButton(e)) return;
                if (screen == Screen.TITLE) { int i = titleIndexAt(pt(e)); if (i >= 0) activateTitle(i); return; }
                if (screen == Screen.CREDITS) { screen = Screen.TITLE; return; }
                if (backBtn.contains(pt(e))) { screen = Screen.TITLE; hoverBack = false; setCursor(Cursor.getDefaultCursor()); return; }
                for (int i = 0; i < previews.length; i++) {
                    if (cardBounds(i).contains(pt(e))) {
                        selected = i;
                        onChosen.accept(Player.Survivor.values()[i]);   // click a character = confirm it
                        return;
                    }
                }
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
        timer = new Timer(16, e -> {
            clock += 0.016;
            for (Animation a : previews) a.update(0.016);
            repaint();
        });
        timer.start();
    }

    /** Back to the title screen (called after a game ends). */
    public void reset() {
        screen = Screen.TITLE;
        hoverBack = false;
        setCursor(Cursor.getDefaultCursor());
    }

    private void handleKey(int code) {
        if (screen == Screen.TITLE) {
            if (code == KeyEvent.VK_UP || code == KeyEvent.VK_W) {
                do titleSel = (titleSel + 2) % 3; while (!titleEnabled(titleSel));
            } else if (code == KeyEvent.VK_DOWN || code == KeyEvent.VK_S) {
                do titleSel = (titleSel + 1) % 3; while (!titleEnabled(titleSel));
            } else if (code == KeyEvent.VK_ENTER || code == KeyEvent.VK_SPACE) activateTitle(titleSel);
            else if (code == KeyEvent.VK_ESCAPE) System.exit(0);
        } else if (screen == Screen.CREDITS) {
            if (code == KeyEvent.VK_ESCAPE || code == KeyEvent.VK_ENTER || code == KeyEvent.VK_SPACE) screen = Screen.TITLE;
        } else {
            if (code == KeyEvent.VK_LEFT || code == KeyEvent.VK_A) selected = 0;
            else if (code == KeyEvent.VK_RIGHT || code == KeyEvent.VK_D) selected = 1;
            else if (code == KeyEvent.VK_ENTER || code == KeyEvent.VK_SPACE) onChosen.accept(Player.Survivor.values()[selected]);
            else if (code == KeyEvent.VK_ESCAPE) screen = Screen.TITLE;
        }
    }

    // The screen is laid out in its logical 1000x650 space; a bigger (maximised) window scales it to fit and centres it.
    private double viewScale = 1, viewOffX, viewOffY;
    private java.awt.Point pt(MouseEvent e) {
        return new java.awt.Point((int) Math.round((e.getX() - viewOffX) / viewScale), (int) Math.round((e.getY() - viewOffY) / viewScale));
    }

    @Override protected void paintComponent(Graphics g0) {
        super.paintComponent(g0);
        Graphics2D g = (Graphics2D) g0;
        g.setColor(new Color(10, 9, 9));
        g.fillRect(0, 0, getWidth(), getHeight());
        double sc = Math.min(getWidth() / (double) W, getHeight() / (double) H);
        viewScale = sc;
        viewOffX = (getWidth() - W * sc) / 2.0;
        viewOffY = (getHeight() - H * sc) / 2.0;
        g.translate(viewOffX, viewOffY);
        g.scale(sc, sc);
        g.clipRect(0, 0, W, H);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(new Color(10, 9, 9));
        g.fillRect(0, 0, W, H);
        g.setColor(new Color(24, 20, 18));
        for (int i = 0; i < 9; i++) g.fillRect(i * (W / 8) - 20, 0, 6, H);   // faint wood-grain bars
        if (screen == Screen.TITLE) drawTitle(g); else if (screen == Screen.CREDITS) drawCredits(g); else drawSelect(g);
    }

    private void centered(Graphics2D g, String s, int y) {
        FontMetrics fm = g.getFontMetrics();
        g.drawString(s, (W - fm.stringWidth(s)) / 2, y);
    }

    // ------------------------------------------------------------------ title menu + credits
    private void drawTitle(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        if (menuBg != null) g.drawImage(menuBg, 0, 0, W, H, null);
        SmokeOverlay.draw(g, W, H, 0.55f);                       // drifting smoke over the house, under the title and buttons
        float flick = Math.sin(clock * 40) * Math.sin(clock * 13) > 0.85 ? 0.78f : 1f;   // the title flickers like a dying bulb
        {                                                        // the title is the SAME scary font as the START / CONTINUE buttons, just huge
            g.setFont(menuFont.deriveFont(124f));
            FontMetrics tf = g.getFontMetrics();
            int tx = (W - tf.stringWidth("PHANTASM")) / 2, ty = 168;
            for (int k = 6; k >= 1; k--) {                       // a dark red glow bleeding out of the letters
                g.setColor(new Color(150, 10, 8, (int) (22 * flick)));
                for (int dx = -k; dx <= k; dx += k) for (int dy = -k; dy <= k; dy += k) g.drawString("PHANTASM", tx + dx, ty + dy);
            }
            g.setColor(new Color(0, 0, 0, 210));                 // hard shadow
            g.drawString("PHANTASM", tx + 5, ty + 6);
            g.setColor(new Color((int) (205 * flick), (int) (30 * flick), (int) (24 * flick)));
            g.drawString("PHANTASM", tx, ty);
        }
        for (int i = 0; i < TITLE_ITEMS.length; i++) {
            Rectangle r = titleButton(i);
            boolean on = titleEnabled(i), sel = i == titleSel && on;
            BufferedImage img = on ? btnMenu : btnMenuOff;
            if (img != null) g.drawImage(img, r.x, r.y, r.width, r.height, null);
            else { g.setColor(on ? Color.WHITE : Color.GRAY); g.fillRoundRect(r.x, r.y, r.width, r.height, 12, 12); }
            if (sel) {
                g.setColor(new Color(205, 40, 30));
                g.setStroke(new BasicStroke(4f));
                g.drawRoundRect(r.x - 3, r.y - 3, r.width + 6, r.height + 6, 16, 16);
            }
            g.setFont(menuFont);
            g.setColor(on ? Color.BLACK : new Color(70, 70, 70));
            FontMetrics fm = g.getFontMetrics();
            g.drawString(TITLE_ITEMS[i], r.x + (r.width - fm.stringWidth(TITLE_ITEMS[i])) / 2, r.y + (r.height + fm.getAscent()) / 2 - 8);
        }
        g.setFont(smallFont);
        g.setColor(new Color(0, 0, 0, 170));
        centered(g, "ESC quits", H - 17);
        g.setColor(new Color(210, 205, 195));
        centered(g, "ESC quits", H - 18);
    }

    private void drawCredits(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        if (menuBg != null) g.drawImage(menuBg, 0, 0, W, H, null);
        g.setColor(new Color(0, 0, 0, 205));
        g.fillRect(0, 0, W, H);
        g.setFont(bigFont);
        g.setColor(new Color(225, 40, 40));
        centered(g, "CREDITS", 90);
        g.setFont(normalFont);
        int y = 150;
        for (String line : CREDITS_LINES) {
            g.setColor(line.startsWith("- ") ? new Color(220, 215, 205) : new Color(255, 226, 120));
            centered(g, line.startsWith("- ") ? line.substring(2) : line, y);
            y += line.isEmpty() ? 14 : 26;
        }
        g.setFont(smallFont);
        g.setColor(new Color(170, 165, 155));
        centered(g, "click or press ESC to go back", H - 28);
    }

    private void drawSelect(Graphics2D g) {
        if (selectBg != null) {                                  // same background as the pause screen
            g.drawImage(selectBg, 0, 0, W, H, null);
            g.setColor(new Color(0, 0, 0, 110));
            g.fillRect(0, 0, W, H);   // slight dim so the cards stay readable
        }
        g.setFont(bigFont);
        g.setColor(new Color(200, 190, 170));
        centered(g, "CHOOSE YOUR SURVIVOR", 80);

        // [LESSON: DSA | Array]
        // types stores indexed Survivor data in a fixed-length array.
        Player.Survivor[] types = Player.Survivor.values();
        for (int i = 0; i < types.length; i++) {
            int cx = W / 4 + i * (W / 2);
            boolean sel = i == selected;
            int bw = CARD_W, bh = CARD_H, bx = cx - bw / 2, by = CARD_Y;
            g.setColor(sel ? new Color(40, 34, 30) : new Color(22, 20, 19));
            g.fillRoundRect(bx, by, bw, bh, 14, 14);
            g.setStroke(new BasicStroke(sel ? 3 : 1));
            g.setColor(sel ? new Color(190, 60, 40) : new Color(70, 64, 58));
            g.drawRoundRect(bx, by, bw, bh, 14, 14);
            BufferedImage f = previews[i].frame();
            if (f.getWidth() > f.getHeight()) f = f.getSubimage(0, 0, f.getHeight(), f.getHeight());   // one character per card, never two
            double sc = Math.min(sel ? 2.4 : 2.0, (CARD_W - 24.0) / f.getWidth());
            int dw = (int) (f.getWidth() * sc), dh = (int) (f.getHeight() * sc);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(f, cx - dw / 2, by + 30 + (sel ? 0 : 14), dw, dh, null);
            g.setFont(bigFont);
            g.setColor(sel ? Color.WHITE : new Color(130, 124, 116));
            String name = types[i].getDisplayName().toUpperCase();
            g.drawString(name, cx - g.getFontMetrics().stringWidth(name) / 2, by + bh - 24);
        }
        g.setFont(normalFont);
        g.setColor(new Color(170, 160, 140));
        centered(g, "A / D, arrows or MOUSE to choose  -  ENTER or CLICK to confirm  -  ESC / BACK to go back", H - 40);
        g.setColor(hoverBack ? new Color(60, 50, 44) : new Color(30, 26, 24));
        g.fillRoundRect(backBtn.x, backBtn.y, backBtn.width, backBtn.height, 10, 10);
        g.setStroke(new BasicStroke(1));
        g.setColor(hoverBack ? new Color(190, 60, 40) : new Color(70, 64, 58));
        g.drawRoundRect(backBtn.x, backBtn.y, backBtn.width, backBtn.height, 10, 10);
        g.setFont(normalFont);
        g.setColor(hoverBack ? Color.WHITE : new Color(170, 160, 140));
        g.drawString("< BACK", backBtn.x + (backBtn.width - g.getFontMetrics().stringWidth("< BACK")) / 2, backBtn.y + 22);
    }
}
