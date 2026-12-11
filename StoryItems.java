package filecode;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * The things lying around one floor: a teddy music box, a radio, a satchel full of papers, a tape recording (floor 2 only)
 * and spare flashlight batteries. Press E next to one:
 *   - music box / radio / satchel: plays its sound and tells one piece of the story (why the child is so afraid of failing);
 *     every floor has its own piece, so the whole story only comes together when you explore all three floors.
 *   - tape: the recording of the child (the objective of floor 2); it is picked up and the quest is told about it.
 *   - battery: picked up; press F when the flashlight is dead to swap it in.
 * Items are scattered at random over the whole floor, far from each other. Sprites: assets/sprites/item_*.png (musicbox, radio, satchel, battery, tape),
 * sounds: assets/audio/musicbox.wav, radio_static.wav, radio_am.wav.
 */
public final class StoryItems {
    public enum Kind { MUSIC_BOX, RADIO, SATCHEL, TAPE, BATTERY }

    /** What happened when E was pressed: GamePanel says the lines, plays the sound, makes the noise and counts the pickup. */
    public static final class Use {
        public final Kind kind;

        // [LESSON: DSA | Array]
        // lines stores indexed String data in a fixed-length array.
        public final String[] lines;
        public final String sound;
        public final double volume, noiseTiles;
        public final boolean collected;
        Use(Kind kind, String[] lines, String sound, double volume, double noiseTiles, boolean collected) {
            this.kind = kind;
            this.lines = lines;
            this.sound = sound;
            this.volume = volume;
            this.noiseTiles = noiseTiles;
            this.collected = collected;
        }
    }

    // ================================================================ the story (index 0 = floor 1, 1 = floor 2, 2 = library)
    // [LESSON: OOP 1 | Encapsulation]
    // Private state; related fields are managed within this class.
    // [LESSON: DSA | 2D array]
    // MUSIC stores indexed String data in nested arrays.
    private static final String[][] MUSIC = {
        {"A teddy bear... with a music box in its chest. It's mine.",
         "Mother wound it every night. 'You Are My Sunshine.'",
         "She only sang along when my grades were good."},
        {"The melody drags. The little key is bent, like it's tired too.",
         "Mother hummed this the night before every exam.",
         "When the song ended she'd say: 'Don't let us down.'"},
        {"It plays all the way through this time.",
         "Mother always stopped before the last line. 'Please don't take my sunshine away.'",
         "Maybe she was afraid too. Of losing me... or of losing the doctor she had planned."}};

    // [LESSON: DSA | 2D array]
    // RADIO stores indexed String data in nested arrays.
    private static final String[][] RADIO = {
        {"...static... '...top of the class. Nothing less.'",
         "That's Father's voice. I know it by heart."},
        {"...static... '...if you fall, don't expect us to catch you.'",
         "He said that at the top of the stairs. I was seven.",
         "I held the railing until my knuckles went white."},
        {"...static... '...we only ever wanted the best for you.'",
         "That's Mother. She sounds so tired."}};

    // [LESSON: DSA | 2D array]
    // SATCHEL stores indexed String data in nested arrays.
    private static final String[][] SATCHEL = {
        {"A school satchel. My name is on the tag.",
         "ACEMEDIC - APPLICATION FORM. Someone already filled in my name.",
         "I never agreed to this. Nobody asked me."},
        {"More papers. A crumpled rejection letter, and a note in red ink:",
         "'Do not tell your father.' I remember hiding under my bed, shaking.",
         "One failed test, and the whole house went silent for a week."},
        {"An acceptance letter... addressed to 'Doctor'. I wasn't even ten when they started calling me that.",
         "They never asked what I wanted to be. A teacher, maybe. A gardener."}};

    // [LESSON: DSA | Array]
    // TAPE stores indexed String data in a fixed-length array.
    private static final String[] TAPE = {
        "A cassette. The label, in my own handwriting: 'For when I'm gone.' I press play...",
        "*click* 'Day 112. I can't sleep. The exam is in three days.'",
        "'If I fail, they'll stop looking at me. Mother will stop singing.'",
        "'I don't want to fall. Not on the stairs, not in class. Not anywhere.'",
        "'If anyone finds this... I'm trying. I'm really, really trying.' *click*",
        "That was my voice. I was so afraid of falling short that I stopped moving at all.",
        "The hatch is past the last gap. I think I know what I have to do."};

    // [LESSON: DSA | Array]
    // AGAIN_MUSIC stores indexed String data in a fixed-length array.
    private static final String[] AGAIN_MUSIC = {"The melody plays again. It hurts a little less this time."};

    // [LESSON: DSA | Array]
    // AGAIN_RADIO stores indexed String data in a fixed-length array.
    private static final String[] AGAIN_RADIO = {"Only static now."};

    // [LESSON: DSA | Array]
    // AGAIN_SATCHEL stores indexed String data in a fixed-length array.
    private static final String[] AGAIN_SATCHEL = {"Nothing else in here."};

    // ================================================================ items
    private static final class Item {
        final Kind kind;
        final double x, y, phase;
        final int floorIdx;
        boolean taken, examined;
        Item(Kind kind, double x, double y, int floorIdx, double phase) {
            this.kind = kind;
            this.x = x;
            this.y = y;
            this.floorIdx = floorIdx;
            this.phase = phase;
        }
    }

    private static final double REACH = 34;                  // px between the player's hitbox and an item for E to work

    // [LESSON: DSA | ArrayList]
    // Resizable, ordered list.
    private final List<Item> items = new ArrayList<>();
    private final int floorIdx;
    private Item near;

    /**
     * @param dist     steps from the arrival to every tile an item may lie on (-1 = not allowed). For floors 1 and 3 build it with
     *                 CollisionMap.distanceField; floor 2 uses PlankBridge.itemSpots().
     * @param avoid    tiles to keep away from (the loose planks)
     * @param withTape true on floor 2: the tape recording is placed too
     */
    // [LESSON: DSA | 2D array]
    // dist stores indexed int data in nested arrays.
    public StoryItems(int floorId, CollisionMap col, int[][] dist, List<Point> avoid, boolean withTape, int batteries, Random rng) {
        this.floorIdx = Math.max(0, Math.min(2, floorId - 1));
        List<Point> cand = new ArrayList<>();
        int rows = col.getRows(), cols = col.getCols(), maxD = 0;
        for (int r = 2; r < rows - 2; r++)
            for (int c = 2; c < cols - 2; c++) {
                if (dist[r][c] < 5 || col.isSolidTile(c, r) || col.getDoorAt(c, r) != null) continue;
                int free = 0;
                if (!col.isSolidTile(c + 1, r)) free++;
                if (!col.isSolidTile(c - 1, r)) free++;
                if (!col.isSolidTile(c, r + 1)) free++;
                if (!col.isSolidTile(c, r - 1)) free++;
                if (free < 3) continue;
                boolean clash = false;
                for (Point a : avoid) if (Math.abs(a.x - c) + Math.abs(a.y - r) < 4) { clash = true; break; }
                if (clash) continue;
                cand.add(new Point(c, r));
                maxD = Math.max(maxD, dist[r][c]);
            }
        Collections.shuffle(cand, rng);
        List<Kind> order = new ArrayList<>();
        if (withTape) order.add(Kind.TAPE);
        order.add(Kind.MUSIC_BOX);
        order.add(Kind.RADIO);
        order.add(Kind.SATCHEL);
        for (int i = 0; i < batteries; i++) order.add(Kind.BATTERY);
        List<Point> placed = new ArrayList<>();
        for (Kind k : order) {
            Point best = null;
            double bestScore = -1;
            for (int n = 0, tried = 0; n < cand.size() && tried < 80; n++) {        // best-candidate sampling: the spot farthest from the others
                Point p = cand.get(n);
                if (k == Kind.TAPE && dist[p.y][p.x] < maxD * 0.45) continue;     // the tape lies deep in the floor, not by the stairs
                tried++;
                double score = Double.MAX_VALUE;
                for (Point q : placed) score = Math.min(score, Math.hypot(p.x - q.x, p.y - q.y));
                if (score > bestScore) { bestScore = score; best = p; }
            }
            if (best == null) continue;
            placed.add(best);
            cand.remove(best);
            int t = GameMap.TILE;
            items.add(new Item(k, best.x * t + t / 2.0, best.y * t + t / 2.0, floorIdx, rng.nextDouble() * 6.28));
        }
        System.out.println("[StoryItems] floor " + floorId + ": " + items.size() + " items scattered");
    }

    // ================================================================ interaction
    /** Call every frame: finds the item in reach. */
    public void update(Player p) {
        near = null;
        double best = Double.MAX_VALUE;
        Rectangle2D hb = p.getHitbox();
        for (Item it : items) {
            if (it.taken) continue;
            Rectangle2D zone = new Rectangle2D.Double(it.x - 14 - REACH, it.y - 14 - REACH, 28 + 2 * REACH, 28 + 2 * REACH);
            if (!zone.intersects(hb)) continue;
            double d = Math.hypot(it.x - hb.getCenterX(), it.y - hb.getCenterY());
            if (d < best) { best = d; near = it; }
        }
    }

    public boolean hasTarget() {
        return near != null;
    }

    /** Identity of the item in reach (for the interaction lock), null if none. */
    public String targetKey() {
        return near == null ? null : "story:" + floorIdx + ":" + (int) near.x + "," + (int) near.y;
    }

    public String prompt() {
        if (near == null) return null;
        switch (near.kind) {
            case MUSIC_BOX: return "Wind up the music box";
            case RADIO:     return "Turn on the radio";
            case SATCHEL:   return "Look through the satchel";
            case TAPE:      return "Pick up the tape recording";
            default:        return "Pick up the battery";
        }
    }

    /** E pressed: null if nothing is in reach. */
    public Use interact() {
        Item it = near;
        if (it == null) return null;
        int f = it.floorIdx;
        switch (it.kind) {
            case MUSIC_BOX:
                if (it.examined) return new Use(it.kind, AGAIN_MUSIC, "musicbox", 0.7, 5, false);
                it.examined = true;
                return new Use(it.kind, MUSIC[f], "musicbox", 0.7, 5, false);
            case RADIO:
                if (it.examined) return new Use(it.kind, AGAIN_RADIO, f == 1 ? "radio_am" : "radio_static", 0.6, 5, false);
                it.examined = true;
                return new Use(it.kind, RADIO[f], f == 1 ? "radio_am" : "radio_static", 0.6, 5, false);
            case SATCHEL:
                if (it.examined) return new Use(it.kind, AGAIN_SATCHEL, null, 0, 0, false);
                it.examined = true;
                return new Use(it.kind, SATCHEL[f], null, 0, 0, false);
            case TAPE:
                it.taken = true;
                near = null;
                return new Use(it.kind, TAPE, "radio_static", 0.35, 3, true);
            default:
                it.taken = true;
                near = null;
                return new Use(it.kind, new String[0], null, 0, 0, true);
        }
    }

    // ================================================================ flashlight battery (Player keeps its fields private, so they are reached by name)
    private static Field fBattery, fDepleted, fOn;

    private static synchronized boolean fields() {
        if (fBattery != null) return true;
        try {
            fBattery = Player.class.getDeclaredField("battery");
            fDepleted = Player.class.getDeclaredField("batteryDepleted");
            fOn = Player.class.getDeclaredField("flashlightOn");
            fBattery.setAccessible(true);
            fDepleted.setAccessible(true);
            fOn.setAccessible(true);
            return true;
        } catch (Exception e) {
            fBattery = null;
            System.err.println("[StoryItems] cannot reach Player's battery fields: " + e);
            return false;
        }
    }

    /** True when the flashlight cannot be switched on any more (it died, or is nearly flat). */
    public static boolean flashlightDead(Player p) {
        if (!fields()) return false;
        try { return !p.isFlashlightOn() && (fDepleted.getBoolean(p) || p.getBattery() <= 5); }
        catch (Exception e) { return false; }
    }

    /** Takes charge off the battery (a flashlight stun costs this much). */
    public static void drainBattery(Player p, double amount) {
        if (!fields()) return;
        try { fBattery.setDouble(p, Math.max(0, p.getBattery() - amount)); }
        catch (Exception e) { /* nothing to do */ }
    }

    /** Takes stamina off the player (0..100). */
    public static void drainStamina(Player p, double amount) {
        try {
            java.lang.reflect.Field st = Decisions.field(Player.class, "stamina");
            if (st != null) st.setDouble(p, Math.max(0, p.getStamina() - amount));
        } catch (Exception e) { /* nothing to do */ }
    }

    /** Safe-room rest: stamina climbs back (+25 per second). The battery does NOT: only a new battery refills the flashlight. */
    public static void refill(Player p, double dt) {
        if (!fields()) return;
        try {
            java.lang.reflect.Field st = Decisions.field(Player.class, "stamina");
            if (st != null) st.setDouble(p, Math.min(100, p.getStamina() + 25 * dt));
        } catch (Exception e) { /* nothing to do */ }
    }

    /** Puts the charge back to a given value (used to stop the flashlight recharging by itself while it is switched off). */
    public static void setBattery(Player p, double value) {
        if (!fields()) return;
        try { fBattery.setDouble(p, value); } catch (Exception e) { /* nothing to do */ }
    }

    /** Items still lying on the floor: {x, y, kind ordinal}. Used for the always-visible highlight. */
    public List<double[]> beacons() {
        List<double[]> l = new java.util.ArrayList<>();
        for (Item it : items) if (!it.taken) l.add(new double[] {it.x, it.y, it.kind.ordinal()});
        return l;
    }

    /** Swaps a fresh battery in: full charge, and the light comes back on. */
    public static void replaceBattery(Player p) {
        if (!fields()) return;
        try { fBattery.setDouble(p, 100); fDepleted.setBoolean(p, false); fOn.setBoolean(p, true); }
        catch (Exception e) { /* nothing to do */ }
    }

    // ================================================================ drawing (map space, under the entities)
    private static BufferedImage imgMusic, imgRadio, imgSatchel, imgBattery, imgTape;
    private static boolean loaded;

    private static synchronized void load() {
        if (loaded) return;
        loaded = true;
        imgMusic = Cabinet.loadSprite("/assets/sprites/item_musicbox.png");
        imgRadio = Cabinet.loadSprite("/assets/sprites/item_radio.png");
        imgSatchel = Cabinet.loadSprite("/assets/sprites/item_satchel.png");
        imgBattery = Cabinet.loadSprite("/assets/sprites/item_battery.png");
        imgTape = Cabinet.loadSprite("/assets/sprites/item_tape.png");
    }

    /** Icon for the HUD badge (null if the sprite is missing). */
    public static BufferedImage batteryIcon() {
        load();
        return imgBattery;
    }

    public void draw(Graphics2D g, double clock) {
        load();
        Object old = g.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        Object aa = g.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        java.awt.Rectangle clip = g.getClipBounds();
        for (Item it : items) {
            if (it.taken) continue;
            if (clip != null && !clip.intersects(it.x - 40, it.y - 40, 80, 80)) continue;
            boolean hot = it == near;
            double pulse = 0.5 + 0.5 * Math.sin(clock * 4 + it.phase);
            g.setColor(new Color(0, 0, 0, 110));                                              // shadow
            g.fill(new Ellipse2D.Double(it.x - 17, it.y + 8, 34, 11));
            if (hot) {
                g.setColor(new Color(255, 230, 140, (int) (70 + 60 * pulse)));
                g.fill(new Ellipse2D.Double(it.x - 28, it.y - 14, 56, 40));
            }
            switch (it.kind) {
                case MUSIC_BOX: sprite(g, imgMusic, it.x, it.y + 14, 46); break;
                case RADIO:     sprite(g, imgRadio, it.x, it.y + 14, 46); break;
                case SATCHEL:   sprite(g, imgSatchel, it.x, it.y + 14, 44); break;
                case BATTERY:   spriteH(g, imgBattery, it.x, it.y + 14, 30); break;
                default:        if (imgTape != null) spriteH(g, imgTape, it.x, it.y + 14, 40); else cassette(g, it.x, it.y + 4); break;
            }
            g.setColor(new Color(255, 240, 190, (int) (40 + 90 * pulse)));                   // a faint glint so it can be spotted in the dark
            double gx = it.x + 12, gy = it.y - 12 - 2 * pulse;
            g.fill(new Ellipse2D.Double(gx - 2, gy - 2, 4, 4));
            g.setStroke(new BasicStroke(1f));
            g.drawLine((int) gx - 5, (int) gy, (int) gx + 5, (int) gy);
            g.drawLine((int) gx, (int) gy - 5, (int) gx, (int) gy + 5);
        }
        if (aa != null) g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, aa);
        if (old != null) g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, old);
    }

    /** Sprite scaled to the given width, its bottom centre at (x, bottom). */
    private static void sprite(Graphics2D g, BufferedImage img, double x, double bottom, double w) {
        if (img == null) { g.setColor(new Color(120, 90, 70)); g.fill(new RoundRectangle2D.Double(x - w / 2, bottom - w * 0.7, w, w * 0.7, 6, 6)); return; }
        double h = w * img.getHeight() / img.getWidth();
        g.drawImage(img, (int) (x - w / 2), (int) (bottom - h), (int) w, (int) h, null);
    }

    /** Sprite scaled to the given height. */
    private static void spriteH(Graphics2D g, BufferedImage img, double x, double bottom, double h) {
        if (img == null) { g.setColor(new Color(220, 140, 30)); g.fill(new RoundRectangle2D.Double(x - 6, bottom - h, 12, h, 4, 4)); return; }
        double w = h * img.getWidth() / img.getHeight();
        g.drawImage(img, (int) (x - w / 2), (int) (bottom - h), (int) w, (int) h, null);
    }

    /** The tape recording: a small cassette drawn in code. */
    private static void cassette(Graphics2D g, double x, double y) {
        double w = 34, h = 22;
        g.setColor(new Color(30, 28, 30));
        g.fill(new RoundRectangle2D.Double(x - w / 2, y - h / 2, w, h, 4, 4));
        g.setColor(new Color(150, 140, 120));
        g.setStroke(new BasicStroke(1.2f));
        g.draw(new RoundRectangle2D.Double(x - w / 2, y - h / 2, w, h, 4, 4));
        g.setColor(new Color(200, 190, 160));
        g.fill(new Rectangle2D.Double(x - w / 2 + 4, y - h / 2 + 3, w - 8, 8));        // label
        g.setColor(new Color(150, 40, 36));
        g.fill(new Rectangle2D.Double(x - w / 2 + 6, y - h / 2 + 5, w - 12, 2));
        g.setColor(new Color(15, 15, 15));
        g.fill(new Ellipse2D.Double(x - 9, y + 0.5, 6, 6));                            // reels
        g.fill(new Ellipse2D.Double(x + 3, y + 0.5, 6, 6));
        g.setColor(new Color(190, 180, 150));
        g.fill(new Ellipse2D.Double(x - 7, y + 2.5, 2, 2));
        g.fill(new Ellipse2D.Double(x + 5, y + 2.5, 2, 2));
    }
}
