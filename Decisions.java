package filecode;

import java.awt.*;
import java.awt.geom.Rectangle2D;
import java.lang.reflect.Field;
import java.util.*;
import java.util.List;

/**
 * "Decisions with real consequences" (floors 1 and 2 and the library; the hospital run is left alone).
 *
 *  - SEARCH:  hold E = careful (slow and noisy, never misses, may turn up a spare battery).
 *             hold SHIFT+E = rushed (twice as fast, quiet, but it can miss the key; the cabinet is empty afterwards either way).
 *  - LURE:    the music box and the radio are carried now (G sets one down). Its noise draws monsters to IT, and the last
 *             burst when it winds down is far louder: stand too close and it drags the monster onto you.
 *  - LIGHT:   the beam can stun, but every stun costs battery, and a lit flashlight glows: monsters nearby notice it.
 *  - MEMORY:  searched cabinets can be hidden in (E). Use the same spot twice and monsters start checking it, and on the
 *             third time they come to it while you are inside. Broken doors and searched cabinets already stay as they are.
 *  - SAFE ROOMS: the small room behind an iron door is monster-proof: they cannot see, hear or enter. Battery, stamina and
 *             health come back there.
 */
public final class Decisions {

    // [LESSON: OOP 4 | Abstraction]
    // Defines a contract that implementing objects must fulfill.
    public interface Host {
        void toast(String text);
        void noise(double x, double y, double radiusPx);
        void sound(String name, double volume);
    }

    // [LESSON: OOP 1 | Encapsulation]
    // Private state; related fields are managed within this class.
    private static final int T = GameMap.TILE;

    private final Host host;
    private final Random rnd = new Random();

    public Decisions(Host host) {
        this.host = host;
    }

    // ================================================================ reset
    public void reset() {
        musicBoxes = radios = 0;
        musicSound = radioSound = null;
        lures.clear();
        uses.clear();
        stand.clear();
        hiddenIn = null;
        rooms.clear();
        roomBuilt.clear();
        stunned.clear();
        glowT = 0;
        adaptT = 10;
        carefulT = rushT = pulseT = 0;
        announcedRoom = false;
        adaptWarned = false;
    }

    // ================================================================ search
    private double carefulT, rushT, pulseT;

    /** Time multiplier for Cabinet.advance. */
    public double searchSpeed(boolean rush) {
        return rush ? 2.2 : 0.6;
    }

    /** Call every frame a cabinet is being searched. Careful searching rattles around and is heard; rushing is nearly silent. */
    public void searchTick(double dt, boolean rush, double px, double py) {
        if (rush) rushT += dt; else carefulT += dt;
        pulseT -= dt;
        if (pulseT <= 0) {
            pulseT = rush ? 99 : 1.3;
            host.noise(px, py, (rush ? 1.5 : 5.0) * T);
        }
    }

    public void searchStop() {
        pulseT = 0;
    }

    /** True if most of this search was rushed. Resets the counters. */
    public boolean finishSearchWasRush() {
        boolean r = rushT > carefulT;
        carefulT = rushT = 0;
        pulseT = 0;
        return r;
    }

    /** A rushed search misses the item now and then. */
    public boolean rushedMiss(boolean pity) {
        return !pity && rnd.nextDouble() < 0.40;
    }

    public boolean carefulBonus() {
        return rnd.nextDouble() < 0.18;
    }

    public String searchPrompt(String label) {
        return "Hold E: search the " + label + " carefully (slow, loud)  |  SHIFT+E: rush it (fast, may miss)";
    }

    // ================================================================ lure or hoard
    private int musicBoxes, radios;
    private String musicSound, radioSound;
    private double musicVol = 1, radioVol = 1;

    private static final class Lure {
        double x, y, t, pulse, len, replay, clip;
        int map;
        double radius;
        boolean music, burst;
    }

    // [LESSON: DSA | ArrayList]
    // Resizable, ordered list.
    private final List<Lure> lures = new ArrayList<>();

    public static boolean isLure(StoryItems.Kind k) {
        return k == StoryItems.Kind.MUSIC_BOX || k == StoryItems.Kind.RADIO;
    }

    public void addLure(StoryItems.Kind k, String sound, double vol) {
        if (k == StoryItems.Kind.MUSIC_BOX) { musicBoxes++; if (sound != null) { musicSound = sound; musicVol = vol; } }
        else { radios++; if (sound != null) { radioSound = sound; radioVol = vol; } }
        host.toast("Picked up the " + (k == StoryItems.Kind.MUSIC_BOX ? "music box" : "radio")
                + ". Press G to set it going. It draws monsters, so choose the moment.");
    }

    public int lureCount() {
        return musicBoxes + radios;
    }

    private double lureCool;

    /** E on a music box / radio: it starts right where you stand. Only one plays at a time, and there is a pause before the next, so it cannot be spammed. */
    public boolean startLure(StoryItems.Kind k, String sound, double vol, double px, double py, int mapId) {
        if (!lures.isEmpty()) { host.toast("It is still playing. Wait for it to stop."); return false; }
        if (lureCool > 0) { host.toast("Give it a moment."); return false; }
        if (k == StoryItems.Kind.MUSIC_BOX) { if (sound != null) { musicSound = sound; musicVol = vol; } }
        else if (sound != null) { radioSound = sound; radioVol = vol; }
        Lure l = new Lure();
        l.map = mapId;
        l.x = px;
        l.y = py;
        l.music = k == StoryItems.Kind.MUSIC_BOX;
        if (l.music) { l.len = 16; l.radius = 14 * T; l.clip = clipLen(musicSound); }
        else { l.len = 11; l.radius = 9 * T; l.clip = clipLen(radioSound); }
        l.t = l.len;
        lures.add(l);
        playLure(l);
        host.toast((l.music ? "The music box starts up." : "The radio crackles to life.") + " Get away from it.");
        return true;
    }

    /** G: sets a carried lure down where you stand. Music box first (louder, longer), then the radio. */
    public void placeLure(double px, double py, int mapId) {
        if (musicBoxes <= 0 && radios <= 0) { host.toast("Nothing to set down."); return; }
        for (Lure l : lures) if (l.map == mapId && Math.hypot(l.x - px, l.y - py) < 2 * T) { host.toast("One is already playing here."); return; }
        Lure l = new Lure();
        l.map = mapId;
        l.x = px;
        l.y = py;
        l.music = musicBoxes > 0;
        if (l.music) { musicBoxes--; l.len = 16; l.radius = 14 * T; l.clip = clipLen(musicSound); }
        else { radios--; l.len = 11; l.radius = 9 * T; l.clip = clipLen(radioSound); }
        l.t = l.len;
        lures.add(l);
        playLure(l);
        host.toast((l.music ? "The music box starts up." : "The radio crackles to life.") + " Get away from it.");
    }

    private static double clipLen(String s) {
        return s == null ? 0 : Math.max(0, InteractionGate.seconds(s, 0));
    }

    private void playLure(Lure l) {
        String s = l.music ? musicSound : radioSound;
        if (s != null) host.sound(s, l.music ? musicVol : radioVol);
        l.replay = Math.max(4.0, l.clip);
    }

    // ================================================================ hiding (the house remembers)
    // [LESSON: DSA | HashMap]
    // Hash-based key/value lookup.
    private final Map<Cabinet, Integer> uses = new HashMap<>();
    private final Map<Cabinet, double[]> stand = new HashMap<>();
    private Cabinet hiddenIn;
    private boolean adaptWarned;
    private double adaptT = 10;

    public boolean hidden() {
        return hiddenIn != null;
    }

    /** The nearest searched cabinet in reach, or null. */
    public Cabinet hideSpot(List<Cabinet> cabs, Rectangle2D hitbox, int reach) {
        Rectangle2D r = new Rectangle2D.Double(hitbox.getX() - reach, hitbox.getY() - reach, hitbox.getWidth() + 2 * reach, hitbox.getHeight() + 2 * reach);
        Cabinet best = null;
        double bd = 1e18;
        for (Cabinet c : cabs) {
            if (!c.isSearched() || !r.intersects(c.bounds)) continue;
            double d = Math.hypot(c.bounds.getCenterX() - hitbox.getCenterX(), c.bounds.getCenterY() - hitbox.getCenterY());
            if (d < bd) { bd = d; best = c; }
        }
        return best;
    }

    public String hidePrompt(Cabinet c) {
        int n = uses.getOrDefault(c, 0);
        return "Press E to hide in the " + c.getLabel() + (n >= 2 ? "  (it knows this spot)" : "");
    }

    public void hide(Cabinet c, Player p) {
        hiddenIn = c;
        int n = uses.merge(c, 1, Integer::sum);
        stand.put(c, new double[] { p.getX(), p.getY() });
        if (p.isFlashlightOn()) p.toggleFlashlight();
        host.toast(n >= 3 ? "You hold your breath... this spot is not safe any more."
                : "You squeeze in and hold your breath. E or a move key to come out.");
    }

    public void unhide() {
        hiddenIn = null;
    }

    // ================================================================ safe rooms
    private static final int ROOM_LIMIT = 260;
    private final Map<Integer, List<boolean[][]>> rooms = new HashMap<>();

    // [LESSON: DSA | HashSet]
    // Stores unique elements using hashing.
    private final Set<Integer> roomBuilt = new HashSet<>();
    private final List<int[]> locked = new ArrayList<>();
    private boolean announcedRoom;
    private boolean inRoom;

    /** Finds the small closed-off rooms behind iron doors (once per floor). */
    public void buildRooms(int floor, GameMap map, List<IronDoor> irons) {
        if (!roomBuilt.add(floor)) return;
        List<boolean[][]> out = new ArrayList<>();
        CollisionMap col = map.getCollision();
        int cols = col.getCols(), rows = col.getRows();

        // [LESSON: DSA | 2D array]
        // doorTiles stores indexed boolean data in nested arrays.
        boolean[][] doorTiles = new boolean[rows][cols];
        for (IronDoor d : irons) for (int r = d.bounds.y / T; r <= (d.bounds.y + d.bounds.height - 1) / T; r++)
            for (int c = d.bounds.x / T; c <= (d.bounds.x + d.bounds.width - 1) / T; c++)
                if (r >= 0 && c >= 0 && r < rows && c < cols) doorTiles[r][c] = true;
        for (int di = 0; di < irons.size(); di++) {
            if (floor == MapRegistry.FLOOR_1 && irons.size() > 1 && di == irons.size() - 1) continue;   // the stairs gate is a gate, not a room
            IronDoor d = irons.get(di);
            int c0 = d.bounds.x / T, r0 = d.bounds.y / T, c1 = (d.bounds.x + d.bounds.width - 1) / T, r1 = (d.bounds.y + d.bounds.height - 1) / T;

            // [LESSON: DSA | 2D array]
            // best stores indexed boolean data in nested arrays.
            boolean[][] best = null;
            int bestN = Integer.MAX_VALUE;
            for (int r = r0 - 1; r <= r1 + 1; r++) for (int c = c0 - 1; c <= c1 + 1; c++) {
                if (r >= r0 && r <= r1 && c >= c0 && c <= c1) continue;
                if (Math.abs(r - r0) + Math.abs(c - c0) > 6) continue;
                if (r < 0 || c < 0 || r >= rows || c >= cols || col.isSolidTile(c, r) || doorTiles[r][c]) continue;

                // [LESSON: DSA | 2D array]
                // seen stores indexed boolean data in nested arrays.
                boolean[][] seen = new boolean[rows][cols];
                int n = flood(col, doorTiles, seen, c, r);
                if (n > 0 && n <= ROOM_LIMIT && n < bestN && !hasPortal(map, seen)) { best = seen; bestN = n; }
            }
            if (best != null) out.add(best);
        }
        rooms.put(floor, out);
    }

    // [LESSON: DSA | 2D array]
    // block stores indexed boolean data in nested arrays.
    private static int flood(CollisionMap col, boolean[][] block, boolean[][] seen, int sc, int sr) {
        int cols = col.getCols(), rows = col.getRows(), n = 0;

        // [LESSON: DSA | ArrayDeque]
        // FIFO queue of grid coordinates for breadth-first exploration.
        ArrayDeque<int[]> q = new ArrayDeque<>();
        q.add(new int[] { sc, sr }); seen[sr][sc] = true;

        // [LESSON: DSA | 2D array]
        // nb stores indexed int data in nested arrays.
        int[][] nb = { {1,0}, {-1,0}, {0,1}, {0,-1} };
        while (!q.isEmpty()) {
            // [LESSON: DSA | Array]
            // p stores indexed int data in a fixed-length array.
            int[] p = q.poll();
            n++;
            if (n > ROOM_LIMIT) return n;
            for (int[] d : nb) {
                int c = p[0] + d[0], r = p[1] + d[1];
                if (c < 0 || r < 0 || c >= cols || r >= rows || seen[r][c] || block[r][c] || col.isSolidTile(c, r)) continue;
                seen[r][c] = true; q.add(new int[] { c, r });
            }
        }
        return n;
    }

    private static boolean hasPortal(GameMap map, boolean[][] seen) {
        for (int r = 0; r < seen.length; r++) for (int c = 0; c < seen[r].length; c++)
            if (seen[r][c] && map.portalAt(new Rectangle(c * T + 20, r * T + 20, 10, 10)) != null) return true;
        return false;
    }

    private boolean inSafeRoom(int floor, double px, double py) {
        List<boolean[][]> rs = rooms.get(floor);
        if (rs == null) return false;
        int c = (int) (px / T), r = (int) (py / T);
        for (boolean[][] room : rs) if (r >= 0 && c >= 0 && r < room.length && c < room[0].length && room[r][c]) return true;
        return false;
    }

    public boolean inSafeRoom() {
        return inRoom;
    }

    /** Seals the room the player is in (monsters cannot path, see or walk into it). Call right before the monster loop; unseal() right after. */
    public void seal(int floor, GameMap map, double px, double py) {
        inRoom = inSafeRoom(floor, px, py);
        if (!inRoom) return;
        CollisionMap col = map.getCollision();
        for (boolean[][] room : rooms.get(floor)) {
            int pc = (int) (px / T), pr = (int) (py / T);
            if (pr < 0 || pc < 0 || pr >= room.length || pc >= room[0].length || !room[pr][pc]) continue;
            for (int r = 0; r < room.length; r++) for (int c = 0; c < room[r].length; c++) {
                if (!room[r][c] || col.isSolidTile(c, r)) continue;
                boolean monsterThere = false;
                for (Monster m : map.getMonsters())
                    if (Math.abs(m.getTileCol() - c) <= 1 && Math.abs(m.getTileRow() - r) <= 1) { monsterThere = true; break; }
                if (monsterThere) continue;
                col.setSolid(c, r, true);
                locked.add(new int[] { c, r });
            }
        }
    }

    public void unseal(GameMap map) {
        CollisionMap col = map.getCollision();
        for (int[] p : locked) col.setSolid(p[0], p[1], false);
        locked.clear();
    }

    // ================================================================ per-frame
    // [LESSON: DSA | Identity-based Set]
    // Stores unique object references using identity rather than value equality.
    private final Set<Monster> stunned = Collections.newSetFromMap(new IdentityHashMap<Monster, Boolean>());
    private double glowT, healAcc;

    /** Everything that runs once per frame while playing (not in the hospital). */
    public void update(double dt, int floor, GameMap map, Player player) {
        List<Monster> ms = map.getMonsters();
        double px = player.getX(), py = player.getY();

        // lures
        if (lureCool > 0) lureCool -= dt;
        for (Iterator<Lure> it = lures.iterator(); it.hasNext(); ) {
            Lure l = it.next();
            if (l.map != floor) continue;
            l.t -= dt;
            l.pulse -= dt;
            l.replay -= dt;
            if (l.pulse <= 0) { l.pulse = 0.9; host.noise(l.x, l.y, l.radius); }
            if (l.replay <= 0 && l.t > 1.5) playLure(l);
            if (l.t <= 0) {                                              // winding down: one last, far louder burst
                host.noise(l.x, l.y, l.radius * 1.7);
                host.sound("jumpscare_flashlight", 0.35);
                if (Math.hypot(l.x - px, l.y - py) < l.radius * 1.7) host.toast("The " + (l.music ? "music box" : "radio") + " shrieks as it dies. Everything heard it.");
                it.remove();
                lureCool = 6;
            }
        }

        // the light: every stun costs battery, and a lit flashlight glows
        for (Monster m : ms) {
            if (m.isStunned()) { if (stunned.add(m)) { StoryItems.drainBattery(player, 15); host.toast("It froze in the beam. The battery took a hit."); } }
            else stunned.remove(m);
        }
        if (player.isFlashlightOn() && player.isAlive()) {
            glowT += dt;
            if (glowT >= 2.5) {                                              // the light is only NOTICED by a monster that is close and can see it
                glowT = 0;
                if (!player.isCrouching()) {
                    CollisionMap col = map.getCollision();
                    for (Monster m : ms) {
                        if (!m.isAlive() || m.isStunned() || m.getThreat() > 0.3) continue;
                        double d = Math.hypot(m.getX() - px, m.getY() - py);
                        if (d < 7 * T && col.hasLineOfSight(m.getTileCol(), m.getTileRow(), player.getTileCol(), player.getTileRow()))
                            m.hear(new Noise(px, py, d + 30));
                    }
                }
            }
        } else glowT = 0;

        // hiding: monsters that learned the spot come to it, and find you
        if (hiddenIn != null) {
            // [LESSON: DSA | Array]
            // sp stores indexed double data in a fixed-length array.
            double[] sp = stand.get(hiddenIn);
            boolean leave = !player.isAlive();
            for (Monster m : ms) {
                if (!m.isAlive() || sp == null || uses.getOrDefault(hiddenIn, 0) < 3) continue;
                if (Math.hypot(m.getX() - sp[0], m.getY() - sp[1]) < 1.7 * T) { leave = true; host.toast("It was waiting right outside!"); }
            }
            if (leave) hiddenIn = null;
        }
        adaptT -= dt;
        if (adaptT <= 0) {
            adaptT = 12;
            adapt(ms, floor);
        }

        // safe rooms: recovery
        if (inRoom && player.isAlive()) {
            StoryItems.refill(player, dt);
            healAcc += dt * 3;
            if (healAcc >= 1) { healAcc -= 1; heal(player, 1); }
            if (!announcedRoom) { announcedRoom = true; host.toast("Safe room. Nothing gets in past the iron door. Rest here."); }
        } else if (!inRoom) announcedRoom = false;
    }

    private void adapt(List<Monster> ms, int floor) {
        Cabinet fav = null;
        int best = 1;
        for (Map.Entry<Cabinet, Integer> e : uses.entrySet()) if (e.getValue() > best) { best = e.getValue(); fav = e.getKey(); }
        if (fav == null) return;
        double[] sp = stand.get(fav);
        if (sp == null) return;
        for (Monster m : ms) {
            if (!m.isAlive() || m.getThreat() > 0 || m.isStunned()) continue;
            double d = Math.hypot(m.getX() - sp[0], m.getY() - sp[1]);
            if (d > 40 * T || d < 3 * T) continue;
            if (rnd.nextDouble() < Math.min(0.85, 0.3 * best)) {
                m.hear(new Noise(sp[0], sp[1], d + 100));
                if (!adaptWarned) { adaptWarned = true; host.toast("It is heading for the place you hid. It remembers."); }
            }
        }
    }

    // ================================================================ drawing
    /** Map space, under the HUD. The lure itself is a small box with a faint glint; its range rings show only in debug mode (`). */
    public void drawWorld(Graphics2D g, int floor, double clock, boolean debug) {
        for (Lure l : lures) {
            if (l.map != floor) continue;
            int x = (int) l.x, y = (int) l.y;
            g.setColor(new Color(0, 0, 0, 100));
            g.fillOval(x - 14, y + 4, 28, 9);
            g.setColor(l.music ? new Color(120, 82, 52) : new Color(70, 74, 70));            // little music box / radio
            g.fillRoundRect(x - 11, y - 8, 22, 15, 4, 4);
            g.setColor(new Color(215, 190, 120, 220));
            g.drawRoundRect(x - 11, y - 8, 22, 15, 4, 4);
            g.setColor(new Color(255, 225, 150, (int) (50 + 60 * (0.5 + 0.5 * Math.sin(clock * 5)))));
            g.fillOval(x + 5, y - 14, 5, 5);
            if (debug) {
                g.setStroke(new BasicStroke(2f));
                g.setColor(new Color(255, 200, 90, 150));
                int r = (int) l.radius;
                g.drawOval(x - r, y - r, 2 * r, 2 * r);                                  // how far it is heard
                g.setColor(new Color(255, 90, 60, 110));
                int r2 = (int) (l.radius * 1.7);
                g.drawOval(x - r2, y - r2, 2 * r2, 2 * r2);                              // the final burst
            }
        }
    }

    /** Screen space. */
    public void drawHud(Graphics2D g, Font font, int w, int h) {
        if (lureCount() > 0) {
            int x = 218, y = 170;
            g.setColor(new Color(0, 0, 0, 150));
            g.fillRoundRect(x, y, 190, 28, 10, 10);
            g.setFont(font);
            g.setColor(new Color(235, 215, 150));
            g.drawString((musicBoxes > 0 ? "Music box x" + musicBoxes : "") + (musicBoxes > 0 && radios > 0 ? "  " : "")
                    + (radios > 0 ? "Radio x" + radios : "") + "  (G)", x + 10, y + 19);
        }
        if (inRoom) {
            g.setFont(font);
            g.setColor(new Color(150, 220, 160, 220));
            g.drawString("SAFE ROOM", w / 2 - 40, 30);
        }
        if (hiddenIn != null) {
            g.setColor(new Color(0, 0, 0, 175));
            g.fillRect(0, 0, w, h);
            g.setColor(new Color(0, 0, 0, 230));
            g.fillRect(0, 0, w, h / 3 - 20);
            g.fillRect(0, h * 2 / 3 + 20, w, h);
            g.setFont(font);
            g.setColor(new Color(210, 200, 190, 220));
            g.drawString("Hiding... (E to come out)", w / 2 - 90, h / 2 + 4);
        }
    }

    // ================================================================ player stats (private fields, reached by name)
    private static final Map<String, Field> FIELDS = new HashMap<>();
    static Field field(Class<?> c, String name) {
        String key = c.getName() + "#" + name;
        if (FIELDS.containsKey(key)) return FIELDS.get(key);
        Field f = null;
        for (Class<?> k = c; k != null && f == null; k = k.getSuperclass()) {
            try { f = k.getDeclaredField(name); f.setAccessible(true); } catch (Exception e) { f = null; }
        }
        FIELDS.put(key, f);
        return f;
    }

    /** Sets health to an exact value (used by the heart system). Silently does nothing if the field is not found. */
    static void setHealth(Player p, int value) {
        try {
            Field f = field(p.getClass(), "health");
            if (f == null) return;
            if (f.getType() == int.class) f.setInt(p, value);
            else if (f.getType() == double.class) f.setDouble(p, value);
        } catch (Exception e) { /* nothing */ }
    }

    /** Heals a little without knowing Entity's internals (silently does nothing if the field is not found). */
    static void heal(Player p, double amount) {
        try {
            Field f = field(p.getClass(), "health");
            if (f == null) return;
            int max = p.getMaxHealth();
            if (f.getType() == int.class) f.setInt(p, (int) Math.min(max, f.getInt(p) + Math.ceil(amount)));
            else if (f.getType() == double.class) f.setDouble(p, Math.min(max, f.getDouble(p) + amount));
        } catch (Exception e) { /* nothing */ }
    }
}
