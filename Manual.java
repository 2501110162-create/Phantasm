package filecode;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;

/**
 * The field manual shown under the controls in the pause menu's Controls Guide: a picture of every material in the game
 * (cabinets, doors, keys, batteries, books, ...) with a short text about what it is for. Scroll with the mouse wheel or W / S.
 * Pictures come from src/assets/sprites/ when they exist; anything missing is drawn as a simple symbol instead.
 */
public final class Manual {
    private enum Icon { SPRITE, HEART, FLASHLIGHT, CABINET, DOOR, HIDE, SAFE, STUN, GHOST, QUEST, BACKPACK, MAP }

    private static final class Entry {
        final String name, text;
        final Icon icon;
        final int chapter;                                    // 0 = the whole game, 1..4 = that map only

        // [LESSON: DSA | Array]
        // imgs stores indexed BufferedImage data in a fixed-length array.
        final BufferedImage[] imgs;
        Entry(int chapter, String name, String text, Icon icon, String... sprites) {
            this.chapter = chapter;
            this.name = name;
            this.text = text;
            this.icon = icon;

            // [LESSON: DSA | ArrayList]
            // Resizable, ordered list.
            List<BufferedImage> l = new ArrayList<>();
            for (String s : sprites) { BufferedImage b = load(s.startsWith("/") ? s : "/assets/sprites/" + s + ".png"); if (b != null) l.add(b); }
            this.imgs = l.toArray(new BufferedImage[0]);
        }
    }

    // [LESSON: OOP 1 | Encapsulation]
    // Private state; related fields are managed within this class.
    private final List<Entry> entries = new ArrayList<>();
    private double scroll;
    private double maxScroll;

    // [LESSON: DSA | Array]
    // TAB_NAMES stores indexed String data in a fixed-length array.
    private static final String[] TAB_NAMES = {"GAME", "CHAPTER 1", "CHAPTER 2", "CHAPTER 3", "CHAPTER 4"};

    // [LESSON: DSA | Array]
    // TAB_PLACE stores indexed String data in a fixed-length array.
    private static final String[] TAB_PLACE = {"", "Floor 1", "Floor 2", "Library", "Hospital"};
    private int tab, reached = 1, current = 1;               // reached = the furthest chapter the player has got to

    // [LESSON: DSA | Array]
    // tabRects stores indexed Rectangle data in a fixed-length array.
    private final Rectangle[] tabRects = new Rectangle[5];


    public Manual() {
        // ---- GAME: what applies on every map
        add(0, "Hearts", "You have three hearts. Every hit from a monster costs one, and losing all three ends the run. They fill up again every time you finish a map. (The hospital run has its own rules.)", Icon.HEART, "/assets/ui/heart_full.png");
        add(0, "Flashlight", "F turns it on and off. It never recharges by itself, and the beam is also what stuns the Phantasm: hold it on the monster until its stun bar fills and it freezes. Looking away drains the bar slowly, not at once.", Icon.FLASHLIGHT);
        add(0, "Spare battery", "Found on the floor. Open the backpack with Q: a spare battery only goes in once the flashlight is completely dead, so use up the charge first, nothing is wasted.", Icon.SPRITE, "item_battery");
        add(0, "Backpack (Q)", "Shows your spare batteries, keys and planks. They are not shown on the screen, only here.", Icon.BACKPACK);
        add(0, "Map (M)", "A zoomed-in map of the places you have already explored. Only the structure is drawn, plus the doors, cabinets and items you have seen. M hides it.", Icon.MAP);
        add(0, "Cabinet", "Press E to search it; it carries on by itself while you stay next to it (moving away stops it). It can hold iron keys, batteries or planks, but sometimes something is waiting inside. Searching carefully is slow but finds more; rushing is quick but can miss.", Icon.CABINET, "cabinet");
        add(0, "Iron door", "Locked until you carry the matching key. Press E at the door. Rooms behind iron doors are safe from monsters.", Icon.DOOR);
        add(0, "Hiding in a cabinet", "Press E at a cabinet you already searched to hide inside. Monsters cannot see you, but use the same spot twice and they start checking it; the third time they wait outside.", Icon.HIDE);
        add(0, "Safe room", "The small rooms behind iron doors. Monsters cannot see, hear or enter them. Rest there to get your stamina back.", Icon.SAFE);
        add(0, "Music box", "Press E next to it and it starts playing right there. Its tune pulls monsters toward it while you slip past. It plays for a short while, only one at a time, and its last loud burst is dangerous if you stand close.", Icon.SPRITE, "item_musicbox");
        add(0, "Radio", "Works like the music box but reaches less far. Use it to draw a monster away from the way you need to go.", Icon.SPRITE, "item_radio");
        add(0, "Satchel", "Papers inside tell a piece of the story: why the child is so afraid. Press E next to it to read.", Icon.SPRITE, "item_satchel");

        // ---- CHAPTER 1: the first floor
        add(1, "Quest", "Search the cabinets for the bronze key and open the first iron gate. Inside the storage room a big cabinet holds the silver key. Carry it to the gate at the stairs: the Phantasm comes, and you must outrun it and reach the stairs.", Icon.QUEST);
        add(1, "Iron keys", "Bronze opens the first gate, silver opens the gate to the stairs. They come out of cabinets and are shown in the backpack.", Icon.SPRITE, "key_bronze", "key_silver");

        // ---- CHAPTER 2: the second floor
        add(2, "Quest", "Parts of the floor are gone. Collect planks, bridge the gaps, find the tape recording and open the hatch down to the library.", Icon.QUEST);
        add(2, "Wooden plank", "Pick up loose planks with E and lay them across the gaps. They are counted in the backpack. If you are one short, you have to jump.", Icon.SPRITE, "plank_1");
        add(2, "Tape recording", "The child's recording. Picking it up (E) is an objective, it moves the story forward and unlocks the hatch.", Icon.SPRITE, "item_tape");

        // ---- CHAPTER 3: the library
        add(3, "Quest", "Read the diary, find the four books, work out the vault code and open the vault. The alarm wakes the library, so run to the exit before the Phantasm gets you.", Icon.QUEST);
        add(3, "The four books", "Each book shows four beads: lit = 1, dark = 0. That is one binary digit of the vault code. Read all four, in the order the diary tells you.", Icon.SPRITE, "item_book_school", "item_book_science", "item_book_world", "item_book_root");
        add(3, "Diary", "It explains how to read the beads and in which order the books go. Press B for your notebook.", Icon.SPRITE, "item_diary");
        add(3, "Vault", "Type the four digits from the books. It opens, but the alarm wakes the library: run.", Icon.SPRITE, "item_vault");

        // ---- CHAPTER 4: the hospital
        add(4, "Quest", "Run along the corridor to the dead end before the Phantasm catches you. There are no hearts here: one touch ends the run.", Icon.QUEST);
        add(4, "Toppling cabinets", "Press E near a cabinet to topple it across the corridor behind you. It slows the Phantasm and can even crush it. You can still reach one after running past it.", Icon.CABINET, "cabinet");
        add(4, "Hopping gaps", "SPACE hops over the low obstacles and broken spots in the corridor. Keep moving: stopping is the one thing it wants.", Icon.STUN);
    }

    private void add(int chapter, String name, String text, Icon icon, String... sprites) {
        entries.add(new Entry(chapter, name, text, icon, sprites));
    }

    /** chapter reached so far, and the chapter of the map the player is on now (the manual opens on that tab). */
    public void setProgress(int reachedChapter, int currentChapter) {
        reached = Math.max(1, Math.min(4, reachedChapter));
        current = Math.max(1, Math.min(4, currentChapter));
    }
    private boolean isOpen(int t) {
        return t == 0 || t <= reached;
    }
    public void changeTab(int d) {
        tab = Math.max(0, Math.min(4, tab + d));
        scroll = 0;
    }

    /** A click on a tab. Returns true when it hit one. */
    public boolean click(int mx, int my) {
        for (int i = 0; i < 5; i++) if (tabRects[i] != null && tabRects[i].contains(mx, my)) { tab = i; scroll = 0; return true; }
        return false;
    }


    public void reset() {
        scroll = 0;
        tab = current;
    }
    public void scroll(double pixels) {
        scroll = Math.max(0, Math.min(maxScroll, scroll + pixels));
    }

    /** Draws the manual inside the rectangle (x, y, w, h). */
    public void draw(Graphics2D g, int x, int y, int w, int h) {
        Object aa = g.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        drawTabs(g, x, y, w, 32);
        y += 40;
        h -= 40;
        Rectangle oldClip = g.getClipBounds();
        g.clipRect(x, y, w, h);
        Font nameF = GameFonts.text(18), textF = GameFonts.text(14);
        final int ICON = 64, ROW_GAP = 14, TEXT_X = x + ICON + 24, TEXT_W = w - ICON - 56;
        double cy = y - scroll;
        boolean open = isOpen(tab);
        if (!open) {                                                          // not reached yet: the chapter stays shut
            g.setFont(GameFonts.ui(30));
            g.setColor(new Color(200, 70, 60));
            String a = TAB_NAMES[tab] + " IS LOCKED", b = "Reach the " + TAB_PLACE[tab].toLowerCase() + " to unlock its guide and quest.";
            g.drawString(a, x + (w - g.getFontMetrics().stringWidth(a)) / 2, y + h / 2 - 6);
            g.setFont(textF);
            g.setColor(new Color(190, 190, 190));
            g.drawString(b, x + (w - g.getFontMetrics().stringWidth(b)) / 2, y + h / 2 + 24);
        }
        for (Entry e : entries) {
            if (!open || e.chapter != tab) continue;
            g.setFont(textF);
            List<String> lines = wrap(g.getFontMetrics(), e.text, TEXT_W);
            int rowH = Math.max(ICON, 24 + lines.size() * 18) + 6;
            if (cy + rowH > y - 4 && cy < y + h + 4) {
                g.setColor(new Color(255, 255, 255, 10));
                g.fill(new RoundRectangle2D.Double(x, cy, w - 14, rowH, 10, 10));
                drawIcon(g, e, x + 10, (int) cy + (rowH - ICON) / 2, ICON);
                g.setFont(nameF);
                g.setColor(new Color(255, 226, 120));
                g.drawString(e.name, TEXT_X, (int) cy + 22);
                g.setFont(textF);
                g.setColor(new Color(220, 220, 220));
                int ty = (int) cy + 42;
                for (String ln : lines) { g.drawString(ln, TEXT_X, ty); ty += 18; }
            }
            cy += rowH + ROW_GAP;
        }
        double total = cy + scroll - y;
        maxScroll = Math.max(0, total - h);
        scroll = Math.min(scroll, maxScroll);
        g.setClip(oldClip);
        if (maxScroll > 0) {                                                  // scroll bar
            int bx = x + w - 8;
            g.setColor(new Color(255, 255, 255, 30));
            g.fillRect(bx, y, 5, h);
            int bh = (int) (h * h / total);
            g.setColor(new Color(200, 190, 170, 160));
            g.fillRect(bx, y + (int) ((h - bh) * (scroll / maxScroll)), 5, bh);
        }
        if (aa != null) g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, aa);
    }

    private void drawTabs(Graphics2D g, int x, int y, int w, int h) {
        int gap = 6, tw = (w - 14 - gap * 4) / 5;
        g.setFont(GameFonts.text(14));
        for (int i = 0; i < 5; i++) {
            Rectangle r = new Rectangle(x + i * (tw + gap), y, tw, h);
            tabRects[i] = r;
            boolean sel = i == tab, ok = isOpen(i);
            g.setColor(sel ? new Color(120, 28, 28) : ok ? new Color(52, 48, 46) : new Color(30, 28, 28));
            g.fillRoundRect(r.x, r.y, r.width, r.height, 10, 10);
            g.setColor(sel ? new Color(225, 90, 70) : new Color(110, 106, 100));
            g.drawRoundRect(r.x, r.y, r.width, r.height, 10, 10);
            String t = ok ? TAB_NAMES[i] : "LOCKED";
            g.setColor(ok ? (sel ? Color.WHITE : new Color(215, 205, 185)) : new Color(120, 116, 110));
            g.drawString(t, r.x + (r.width - g.getFontMetrics().stringWidth(t)) / 2, r.y + 21);
        }
    }

    // ------------------------------------------------------------------ pictures
    private void drawIcon(Graphics2D g, Entry e, int x, int y, int s) {
        g.setColor(new Color(0, 0, 0, 120));
        g.fillRoundRect(x, y, s, s, 10, 10);
        if (e.imgs.length > 0) {                                              // real sprites, side by side if there are several
            int n = e.imgs.length, cols = n > 1 ? 2 : 1, rows = (n + cols - 1) / cols, cell = s / cols;
            for (int i = 0; i < n; i++) {
                BufferedImage b = e.imgs[i];
                int cx = x + (i % cols) * cell, cyy = y + (i / cols) * cell + (rows == 1 ? (s - cell) / 2 : 0);
                double k = Math.min((cell - 6) / (double) b.getWidth(), (cell - 6) / (double) b.getHeight());
                int dw = (int) (b.getWidth() * k), dh = (int) (b.getHeight() * k);
                g.drawImage(b, cx + (cell - dw) / 2, cyy + (cell - dh) / 2, dw, dh, null);
            }
            return;
        }
        int m = s / 8, a = x + m, b = y + m, d = s - 2 * m;                   // a symbol when there is no picture
        g.setStroke(new BasicStroke(2.2f));
        switch (e.icon) {
            case HEART: {
                Path2D.Double p = new Path2D.Double();
                p.moveTo(a + d / 2.0, b + d * 0.95);
                p.curveTo(a - d * 0.2, b + d * 0.45, a + d * 0.02, b - d * 0.12, a + d / 2.0, b + d * 0.28);
                p.curveTo(a + d * 0.98, b - d * 0.12, a + d * 1.2, b + d * 0.45, a + d / 2.0, b + d * 0.95);
                g.setColor(new Color(200, 32, 38));
                g.fill(p);
                break;
            }
            case FLASHLIGHT:
                g.setColor(new Color(90, 90, 95));
                g.fillRoundRect(a + d / 4, b + d / 3, d / 2, d * 2 / 3, 6, 6);
                g.setColor(new Color(190, 190, 195));
                g.fillRoundRect(a + d / 6, b, d * 2 / 3, d / 3, 6, 6);
                g.setColor(new Color(255, 240, 170, 150));
                g.fillOval(a + d / 5, b - d / 8, d * 3 / 5, d / 4);
                break;
            case CABINET:
                g.setColor(new Color(96, 64, 40));
                g.fillRoundRect(a, b, d, d, 6, 6);
                g.setColor(new Color(50, 32, 20));
                g.drawRoundRect(a, b, d, d, 6, 6);
                g.drawLine(a + d / 2, b, a + d / 2, b + d);
                g.setColor(new Color(210, 180, 90));
                g.fillOval(a + d / 2 - 7, b + d / 2 - 3, 5, 6);
                g.fillOval(a + d / 2 + 3, b + d / 2 - 3, 5, 6);
                break;
            case DOOR:
                g.setColor(new Color(70, 72, 78));
                g.fillRect(a + 3, b, d - 6, d);
                g.setColor(new Color(30, 30, 34)); for (int i = 1; i < 4; i++) g.drawLine(a + 3 + i * (d - 6) / 4, b, a + 3 + i * (d - 6) / 4, b + d);
                g.setColor(new Color(210, 170, 70));
                g.fillOval(a + d / 2 - 5, b + d / 2 - 5, 10, 10);
                break;
            case HIDE:
                g.setColor(new Color(96, 64, 40));
                g.fillRoundRect(a, b, d, d, 6, 6);
                g.setColor(Color.BLACK);
                g.fillRect(a + d / 4, b + d / 5, d / 2, d * 3 / 5);
                g.setColor(new Color(255, 255, 255, 220));
                g.fillOval(a + d / 3, b + d / 3, 6, 6);
                g.fillOval(a + d / 2 + 2, b + d / 3, 6, 6);
                break;
            case SAFE:
                g.setColor(new Color(60, 110, 70));
                g.fillRoundRect(a, b + d / 4, d, d * 3 / 4, 6, 6);
                g.setColor(new Color(60, 110, 70)); g.fillPolygon(new int[] {a - 4, a + d / 2, a + d + 4}, new int[] {b + d / 4, b, b + d / 4}, 3);
                g.setColor(new Color(235, 235, 225));
                g.fillRect(a + d / 2 - 5, b + d / 2, 10, d / 2);
                break;
            case STUN:
                g.setColor(new Color(255, 230, 120));
                g.fill(new Ellipse2D.Double(a, b, d, d));
                break;
            case QUEST:
                g.setColor(new Color(214, 200, 160));
                g.fillRoundRect(a + 4, b, d - 8, d, 4, 4);
                g.setColor(new Color(90, 70, 40)); for (int i = 0; i < 4; i++) g.drawLine(a + 10, b + 9 + i * d / 5, a + d - 10, b + 9 + i * d / 5);
                g.setColor(new Color(190, 40, 40));
                g.fillOval(a + d - 18, b + d - 18, 12, 12);
                break;
            case BACKPACK:
                g.setColor(new Color(110, 84, 50));
                g.fillRoundRect(a + 4, b + 6, d - 8, d - 6, 12, 12);
                g.setColor(new Color(70, 52, 30));
                g.drawRoundRect(a + 4, b + 6, d - 8, d - 6, 12, 12);
                g.drawArc(a + d / 4, b - 4, d / 2, d / 3, 0, 180);
                g.fillRect(a + d / 3, b + d / 2, d / 3, d / 4);
                break;
            case MAP:
                g.setColor(new Color(40, 42, 46));
                g.fillRect(a, b, d, d);
                g.setColor(new Color(138, 128, 112));
                g.drawRect(a, b, d, d);
                g.drawLine(a + d / 3, b, a + d / 3, b + d * 2 / 3);
                g.drawLine(a + d / 3, b + d * 2 / 3, a + d, b + d * 2 / 3);
                g.setColor(Color.WHITE);
                g.fillRect(a + d / 2, b + d / 3, 6, 6);
                break;
            default:                                                          // GHOST
                g.setColor(new Color(215, 215, 225));
                g.fillRoundRect(a, b, d, d, d, d);
                g.fillRect(a, b + d / 2, d, d / 2);
                g.setColor(Color.BLACK);
                g.fillOval(a + d / 4, b + d / 3, 8, 11);
                g.fillOval(a + d * 5 / 8, b + d / 3, 8, 11);
        }
    }

    private static List<String> wrap(FontMetrics fm, String text, int width) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (String word : text.split(" ")) {
            String trial = cur.length() == 0 ? word : cur + " " + word;
            if (fm.stringWidth(trial) > width && cur.length() > 0) { out.add(cur.toString()); cur = new StringBuilder(word); }
            else cur = new StringBuilder(trial);
        }
        if (cur.length() > 0) out.add(cur.toString());
        return out;
    }

    private static BufferedImage load(String path) {
        try (InputStream in = Manual.class.getResourceAsStream(path)) {
            return in == null ? null : ImageIO.read(in);
        } catch (Exception e) { return null; }
    }
}
