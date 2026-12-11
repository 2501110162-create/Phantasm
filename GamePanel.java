package filecode;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.RadialGradientPaint;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

/**
 * The gameplay screen: a Swing JPanel that owns the game loop (fixed 60 Hz update, render on repaint)
 * and the in-game state machine PLAYING <-> PAUSED, then GAME_OVER or ESCAPED.
 */
@SuppressWarnings({"serial", "this-escape"})

// [LESSON: OOP 2 | Inheritance]
// Reuses accessible behavior from JPanel; this class specializes that parent type.
// [LESSON: OOP 4 | Abstraction]
// Implements an interface contract so callers can use the declared behavior.
public class GamePanel extends JPanel implements Runnable {
    public static final int SCREEN_W = 1000, SCREEN_H = 650;     // exactly 20 x 13 tiles of 50px
    public static final double ZOOM = 1.0;

    // [LESSON: OOP 1 | Encapsulation]
    // Private state; related fields are managed within this class.
    private static final int DOOR_REACH = 28;                    // pixels around a door the player can use it from

    private enum State { INACTIVE, PLAYING, PAUSED, GAME_OVER, ESCAPED, CHASE, LEAP }

    private final KeyHandler keys = new KeyHandler();
    private final Lighting lighting = new Lighting();
    private final UI ui = new UI();
    private final Dialogue dialogue = new Dialogue();
    private final Transition transition = new Transition();
    private final Runnable onExitToMenu;

    // [LESSON: DSA | ArrayList]
    // Resizable, ordered list.
    private final List<Noise> noises = new ArrayList<>();
    private final Font titleFont = GameFonts.ui(64);
    private final Font normalFont = GameFonts.ui(16);
    private final Font smallFont = GameFonts.ui(13);

    private Thread loop;
    private volatile boolean running;
    private volatile State state = State.INACTIVE;

    private MapRegistry maps;
    private Player player;
    private SystemQuest quest;
    private double camX, camY;
    private boolean debug;
    private double clock, threat, gameOverDelay;
    private volatile int mouseX, mouseY;
    private volatile boolean mouseSeen;

    // ---- flashlight aiming + stun hit test ----
    private static final boolean MOUSE_AIM_ENABLED = true;
    private static final double BEAM_RANGE = 460, BEAM_HALF_ANGLE = 0.30;
    private double aimAngle = Math.PI / 2;
    private volatile boolean mouseAim;
    private double lastDx, lastDy;
    private double lightX, lightY;

    // ---- cabinets, iron doors, keys ----
    private static final int SEARCH_REACH = 30;
    private static final boolean GUARANTEE_KEY = true;
    private static final boolean IRON_KEY_CONSUMED = true;
    private static final int KEY0_CABINETS = 5;                // cabinets lying around the floor (they hold the bronze key)
    private static final int STORAGE_CABINETS = 1;             // the ONE big cabinet inside the room behind the bronze door (always holds the silver key)
    private final java.util.Random rng = new java.util.Random();
    private LibraryPuzzle lib;                                          // the library maze: familiar books, binary code, vault, exit
    private final LibraryPuzzle.Host libHost = new LibraryPuzzle.Host() {
        // [LESSON: OOP 3 | Polymorphism]
        // Overrides inherited behavior.
        @Override public void toast(String text) {
            ui.toast(text);
        }
        @Override public void say(String... lines) {
            dialogue.clear();
            dialogue.say(lines);
        }
        @Override public void noise(double x, double y, double radiusPx) {
            Noise nz = new Noise(x, y, radiusPx);
            noises.add(nz);
            for (Monster m : maps.current().getMonsters()) if (m.isAlive() && nz.reaches(m.getX(), m.getY())) m.hear(nz);
        }
        @Override public void flag(String name) {
            quest.setFlag(name);
        }
        @Override public void sound(String name, double volume) {
            Sound.play(name, volume);
        }
        @Override public void hunt(boolean on) {                         // vault chase: every monster on this map hunts relentlessly
            for (Monster m : maps.current().getMonsters()) {
                if (m instanceof Monster.Crawler) ((Monster.Crawler) m).setHunt(on);
                if (on && m.isAlive()) {                                 // and it screams up out of the dark
                    Noise nz = new Noise(m.getX(), m.getY(), 40 * GameMap.TILE);
                    m.hear(nz);
                }
            }
        }
    };
    // global interaction lock: no double triggers, no overlapping sound or text (see InteractionGate)
    private final InteractionGate gate = new InteractionGate();
    // the last level: fake awakening, timed escape from the Phantasm, real awakening (see HospitalRun)
    private HospitalRun hosp = new HospitalRun();
    private final HospitalRun.Host hospHost = new HospitalRun.Host() {
        @Override public void say(String... lines) {
            dialogue.clear();
            dialogue.say(lines);
        }
        @Override public void toast(String text) {
            ui.toast(text);
        }
        @Override public void sound(String name, double volume) {
            Sound.play(name, volume);
        }
        @Override public void flag(String name) {
            quest.setFlag(name);
        }
        @Override public boolean talking() {
            return dialogue.isActive();
        }
        @Override public void caught() {                                   // the Phantasm got you: full-screen jumpscare, then it is over
            player.takeDamage(100000);                                         // only the Phantasm kills (Autophobia never does)
        }
    };
    // lure / light / search / hiding / safe-room decisions (see Decisions)
    private final Decisions dec = new Decisions(new Decisions.Host() {
        @Override public void toast(String text) {
            ui.toast(text);
        }
        @Override public void sound(String name, double volume) {
            Sound.play(name, volume);
        }
        @Override public void noise(double x, double y, double radiusPx) {
            Noise nz = new Noise(x, y, radiusPx);
            noises.add(nz);
            for (Monster m : maps.current().getMonsters()) if (m.isAlive() && nz.reaches(m.getX(), m.getY())) m.hear(nz);
        }
    });
    // ---- three hearts instead of a health bar: every hit costs one, the third ends the run (not in the hospital), each new map refills them
    private int hearts = 3, lastHp = -1;
    private static final double EXTRA_DRAIN = 100.0 / 150.0 - 100.0 / 180.0;      // flashlight: 3 min -> 2.5 min of light (Player drains the first part)
    private final Minimap minimap = new Minimap();                        // M: fog-of-war map of what you already explored
    private boolean mapOn = true;
    private int chapterReached;                                             // 0 = not set yet; 1..4 = furthest map reached (the manual chapters)
    private boolean rollMusic;                                              // the storyline music is playing
    private final StorylineRoll roll = new StorylineRoll();                 // the story told like the end of a movie
    private final Inventory inv = new Inventory();                          // Q: the grid inventory (batteries, planks, keys)
    private final Atmosphere atmo = new Atmosphere();                       // cold grade, fog, far-off sounds, heartbeat, floor clutter
    private final WakeUp wake = new WakeUp();                              // eyelids flutter open after the intro
    private final LibraryScare libScare = new LibraryScare();            // ghost face when caught in the library mid-chase
    /** After the intro cutscene: start under closed eyelids that flutter open (see WakeUp). */
    public void beginWake() {
        wake.start();
        wakeTalk = true;
    }

    /** Doors, cabinets, books and the vault get a faint pool of light so you can always see where to run and what to reach. */
    private List<Lighting.Light> withObjectGlow(List<Lighting.Light> base) {
        List<Lighting.Light> l = new ArrayList<>(base);
        int id = maps.getCurrentId();
        Color c = new Color(150, 170, 160);
        for (Cabinet cb : cabinets.getOrDefault(id, Collections.<Cabinet>emptyList()))
            l.add(new Lighting.Light(cb.bounds.getCenterX(), cb.bounds.getCenterY(), cb.isSearched() ? 55 : 85, cb.isSearched() ? new Color(90, 100, 95) : c, 0));
        for (IronDoor d : ironDoors.getOrDefault(id, Collections.<IronDoor>emptyList()))
            l.add(new Lighting.Light(d.bounds.getCenterX(), d.bounds.getCenterY(), 105, new Color(190, 150, 110), 0));
        if (lib != null && id == MapRegistry.LIBRARY)
            for (double[] b : lib.beacons()) l.add(new Lighting.Light(b[0], b[1], b[2], new Color(205, 180, 120), 0));
        return l;
    }

    private static final double CABINET_SCARE_CHANCE = 0.22;     // chance that opening a cabinet is a trap
    /** Swaps a spare battery into a dead flashlight (F or a click in the inventory). A flashlight with charge left refuses: nothing is wasted. */
    private void useSpareBattery() {
        if (batteriesCarried <= 0) { ui.toast("No spare battery."); return; }
        if (!StoryItems.flashlightDead(player)) { ui.toast("The flashlight still has charge. Use it up first, a battery is not wasted."); return; }
        batteriesCarried--;
        StoryItems.replaceBattery(player);
        ui.toast("New battery in (" + batteriesCarried + " left). The light flickers back on.");
    }

    private void fillInventory() {
        inv.clear();
        int floor = maps.getCurrentId();
        double bat = player.getBattery();
        inv.add(new Inventory.Slot(StoryItems.batteryIcon(), new Color(230, 200, 90), "Flashlight",
                StoryItems.flashlightDead(player) ? "Dead - needs a battery" : "Charge " + (int) bat + "%  (F on/off)", 1, bat / 100.0, null));
        int doors = ironDoors.getOrDefault(floor, Collections.<IronDoor>emptyList()).size();
        for (int i = 0; i < doors; i++)
            if (heldKeys.contains(keyId(floor, i))) inv.add(new Inventory.Slot(keyImg[i % 2], new Color(200, 170, 90), keyName(i) + " Iron Key", "Opens an iron door", 1, -1, null));
        if (batteriesCarried > 0)
            inv.add(new Inventory.Slot(StoryItems.batteryIcon(), new Color(120, 220, 120), "Spare battery", "Click to put in a DEAD flashlight", batteriesCarried, -1, this::useSpareBattery));
        if (planksCarried > 0)
            inv.add(new Inventory.Slot(PlankBridge.icon(), new Color(150, 110, 60), "Wooden plank", "Lay it across a gap (E)", planksCarried, -1, null));
    }

    /** Pulsing halos on everything you can interact with. Drawn over the dark and not blocked by walls, so they can be seen from far away. */
    private void drawBeacons(Graphics2D g2) {
        int id = maps.getCurrentId();
        if (id == MapRegistry.HOSPITAL) return;
        for (Cabinet c : cabinets.getOrDefault(id, Collections.<Cabinet>emptyList()))
            if (!c.isSearched()) halo(g2, c.bounds.getCenterX(), c.bounds.getCenterY(), 40, 110, 230, 190);
        for (IronDoor d : ironDoors.getOrDefault(id, Collections.<IronDoor>emptyList()))
            halo(g2, d.bounds.getCenterX(), d.bounds.getCenterY(), 52, 255, 170, 70);
        if (lib != null && id == MapRegistry.LIBRARY)
            for (double[] b : lib.beacons()) halo(g2, b[0], b[1], 44, 255, 215, 120);
        StoryItems si = story.get(id);
        if (si != null)
            for (double[] b : si.beacons()) {
                boolean battery = (int) b[2] == StoryItems.Kind.BATTERY.ordinal();
                if (battery) halo(g2, b[0], b[1], 34, 120, 255, 140); else halo(g2, b[0], b[1], 38, 255, 235, 150);
            }
        PlankBridge pb = planks.get(id);
        if (pb != null) for (Point t : pb.loosePlankTiles()) halo(g2, (t.x + 0.5) * GameMap.TILE, (t.y + 0.5) * GameMap.TILE, 34, 255, 150, 90);
    }

    /** Doors, cabinets and items for the minimap (it only draws the ones on tiles you have explored). */
    private List<Minimap.Marker> mapMarkers() {
        int id = maps.getCurrentId();
        List<Minimap.Marker> out = new ArrayList<>();
        for (Cabinet c : cabinets.getOrDefault(id, Collections.<Cabinet>emptyList()))
            out.add(new Minimap.Marker(c.bounds.getCenterX(), c.bounds.getCenterY(), c.isSearched() ? new Color(80, 110, 120) : new Color(80, 200, 255), false));
        for (IronDoor d : ironDoors.getOrDefault(id, Collections.<IronDoor>emptyList()))
            out.add(new Minimap.Marker(d.bounds.getCenterX(), d.bounds.getCenterY(), new Color(255, 150, 50), true));
        if (lib != null && id == MapRegistry.LIBRARY)
            for (double[] b : lib.beacons()) out.add(new Minimap.Marker(b[0], b[1], new Color(255, 215, 90), false));
        StoryItems si = story.get(id);
        if (si != null)
            for (double[] b : si.beacons()) {
                boolean battery = (int) b[2] == StoryItems.Kind.BATTERY.ordinal();
                out.add(new Minimap.Marker(b[0], b[1], battery ? new Color(90, 255, 120) : new Color(255, 235, 110), false));
            }
        PlankBridge pb = planks.get(id);
        if (pb != null) for (Point t : pb.loosePlankTiles()) out.add(new Minimap.Marker((t.x + 0.5) * GameMap.TILE, (t.y + 0.5) * GameMap.TILE, new Color(255, 120, 70), false));
        return out;
    }

    private void halo(Graphics2D g2, double wx, double wy, double radius, int r, int gr, int b) {
        double sx = (wx - camX) * ZOOM, sy = (wy - camY) * ZOOM, rad = radius * ZOOM * (1 + 0.12 * Math.sin(clock * 3 + wx * 0.01));
        if (sx < -rad || sy < -rad || sx > SCREEN_W + rad || sy > SCREEN_H + rad) return;
        int a = (int) (95 + 40 * Math.sin(clock * 3 + wx * 0.01 + wy * 0.013));
        g2.setPaint(new RadialGradientPaint(new Point2D.Double(sx, sy), (float) rad, new float[] {0f, 0.45f, 1f},
                new Color[] {new Color(r, gr, b, a), new Color(r, gr, b, a / 3), new Color(r, gr, b, 0)}));
        g2.fill(new Ellipse2D.Double(sx - rad, sy - rad, rad * 2, rad * 2));
    }

    /** What this Autophobia appearance costs or gives. */
    private void applyAutophobiaEffect(Autophobia.Variant v) {
        switch (v) {
            case DRAIN_BATTERY: StoryItems.drainBattery(player, 20); ui.toast("The scream drained your flashlight."); break;
            case DRAIN_STAMINA: StoryItems.drainStamina(player, 60); ui.toast("Your legs go weak."); break;
            case GIFT: batteriesCarried++; ui.toast("A battery lies at your feet. Something wanted you to have it (" + batteriesCarried + ")."); break;
            default: break;
        }
    }

    // ---- the Phantasm leaves signs: bloody prints, and creaks / knocks / steps from where it is ----
    private static final class Print { double x, y, ang, age; int side; }
    private final List<Print> prints = new ArrayList<>();
    private final Map<Monster, Point2D.Double> lastPrint = new java.util.WeakHashMap<>();
    private int printFloor = -1;
    private double hauntSoundT = 10;

    // [LESSON: DSA | Array]
    // HAUNT_SOUNDS stores indexed String data in a fixed-length array.
    private static final String[] HAUNT_SOUNDS = {"atmo_creak", "atmo_knock", "atmo_steps", "atmo_door_far"};

    private void updateHaunt(double dt, GameMap map) {
        int floor = maps.getCurrentId();
        if (floor != printFloor) { prints.clear(); lastPrint.clear(); printFloor = floor; }
        if (floor == MapRegistry.HOSPITAL) return;
        for (int i = prints.size() - 1; i >= 0; i--) { prints.get(i).age += dt; if (prints.get(i).age > 50) prints.remove(i); }
        Monster nearest = null;
        double nd = 1e9;
        for (Monster m : map.getMonsters()) {
            if (!(m instanceof Monster.Crawler) || !m.isAlive() || !m.canBeLit()) continue;
            Point2D.Double lp = lastPrint.get(m);
            double d = lp == null ? 1e9 : Math.hypot(m.getX() - lp.x, m.getY() - lp.y);
            if (lp == null) lastPrint.put(m, new Point2D.Double(m.getX(), m.getY()));
            else if (d > 34) {
                Print p = new Print();
                p.x = m.getX();
                p.y = m.getY() + 6;
                p.ang = Math.atan2(m.getY() - lp.y, m.getX() - lp.x);
                p.side = prints.size() % 2;
                prints.add(p);
                if (prints.size() > 70) prints.remove(0);
                lp.setLocation(m.getX(), m.getY());
            }
            double pd = Math.hypot(m.getX() - player.getX(), m.getY() - player.getY());
            if (pd < nd) { nd = pd; nearest = m; }
        }
        hauntSoundT -= dt;
        if (hauntSoundT <= 0) {
            hauntSoundT = 9 + rng.nextDouble() * 9;
            if (nearest != null && nd < 15 * GameMap.TILE && nd > 4 * GameMap.TILE && player.isAlive()) {
                double pan = Math.max(-1, Math.min(1, (nearest.getX() - player.getX()) / 300.0));
                AtmoSound.play(HAUNT_SOUNDS[rng.nextInt(HAUNT_SOUNDS.length)], 0.85, pan, 0.4);
            }
        }
    }

    private void drawPrints(Graphics2D g2) {
        for (Print p : prints) {
            int a = (int) (150 * Math.max(0, 1 - p.age / 50));
            if (a <= 3) continue;
            g2.setColor(new Color(110, 12, 12, a));
            double ox = -Math.sin(p.ang) * (p.side == 0 ? 5 : -5), oy = Math.cos(p.ang) * (p.side == 0 ? 5 : -5);
            g2.fill(new Ellipse2D.Double(p.x + ox - 4, p.y + oy - 2.5, 8, 5));
        }
    }

    private double huntTimer;                                    // while > 0 every crawler hunts (after Autophobia shouts)

    /** Autophobia leaps out of a cabinet: the scream carries across the whole floor and the Phantasm comes for you. */
    private void autophobiaFromCabinet() {
        autophobia.spawn(player.getX(), player.getY(), Autophobia.Variant.SCREAM);      // the trap is always the real scream
        for (Monster m : maps.current().getMonsters()) {
            if (!m.isAlive()) continue;
            m.hear(new Noise(player.getX(), player.getY(), 60 * GameMap.TILE));
            if (m instanceof Monster.Crawler) ((Monster.Crawler) m).setHunt(true);
        }
        huntTimer = 16;
        dialogue.clear();
        dialogue.say("That scream... it heard. RUN!");
    }

    private boolean wakeTalk;                                    // the "where am I?" lines, said once the eyes are open
    private final Map<Monster, Double> seen = new java.util.WeakHashMap<>();
    private static final double PERIPHERAL = 3.4 * GameMap.TILE;  // how far you notice something at the edge of your vision (nearer and clear of walls)

    /** 0..1: how visible a monster is. Inside the flashlight cone, or close by in your peripheral vision. Fades in/out smoothly. */
    private double monsterSeen(Monster m) {
        if (graceT > 0 && maps.getCurrentId() != MapRegistry.HOSPITAL) return 0;           // asleep for the first minute
        boolean visible = true;
        if (lighting.isEnabled() && chase == null && leap == null && !m.isHuntingNow()) {          // scripted chase / hunts: always seen
            CollisionMap col = maps.current().getCollision();
            double px = player.getX(), py = player.getY() - 20;
            double mx = m.getX(), my = m.getY() - 14;
            double d = Math.hypot(mx - px, my - py);
            boolean los = col.hasLineOfSight(m.getTileCol(), m.getTileRow(), (int) (player.getX() / GameMap.TILE), (int) (player.getY() / GameMap.TILE));
            visible = los && d < PERIPHERAL;
            if (!visible && los && player.isFlashlightOn() && player.isAlive() && !StoryItems.flashlightDead(player)) {
                double dx = mx - lightX, dy = my - lightY, dl = Math.hypot(dx, dy);
                double diff = Math.abs(Math.IEEEremainder(Math.atan2(dy, dx) - aimAngle, 2 * Math.PI));
                visible = dl < 520 && diff < 0.55;
            }
        }
        double cur = seen.getOrDefault(m, 0.0);
        cur += ((visible ? 1 : 0) - cur) * (visible ? 0.35 : 0.12);
        seen.put(m, cur);
        return cur;
    }
    private boolean gateSpeaks;
    private double gateAudio;
    // ESC pause screen (grunge background, six buttons). A click or key only QUEUES the choice; update() carries it out.
    private final PauseMenu pauseMenu = new PauseMenu(a -> pendingPause = a);
    private volatile PauseMenu.Action pendingPause;
    private State lastState = State.INACTIVE;
    private Runnable onSelectCharacter = () -> { };

    // [LESSON: DSA | Array]
    // PAUSE_KEYS stores indexed int data in a fixed-length array.
    private static final int[] PAUSE_KEYS = {KeyEvent.VK_UP, KeyEvent.VK_DOWN, KeyEvent.VK_LEFT, KeyEvent.VK_RIGHT, KeyEvent.VK_W, KeyEvent.VK_A,
                                             KeyEvent.VK_S, KeyEvent.VK_D, KeyEvent.VK_ENTER, KeyEvent.VK_SPACE};
    private final Footsteps footsteps = new Footsteps();                 // walking / running sounds
    private final Autophobia autophobia = new Autophobia();                // rare harmless jumpscare (no damage, vanishes after ~1 s)
    private final ScareFace scare = new ScareFace();                   // the ghost face that fills the screen when the monster is very close

    // [LESSON: DSA | HashMap]
    // Hash-based key/value lookup.
    private final Map<Integer, StoryItems> story = new HashMap<>();     // floor id -> music box, radio, satchel, tape and batteries lying around
    private int batteriesCarried;
    private boolean batteryLowWarned, batteryDeadWarned;
    private final Map<Integer, PlankBridge> planks = new HashMap<>();   // floor id -> its broken floors + loose planks (Floor002 only)
    private int planksCarried;
    private final Map<Integer, List<Cabinet>> cabinets = new HashMap<>();
    private final Map<Integer, List<IronDoor>> ironDoors = new HashMap<>();
    private final Map<Integer, Integer> keysDropped = new HashMap<>();
    private Cabinet nearCabinet, searchTarget, hideSpot;
    private boolean autoSearch;                                  // a search that was started with one press of E
    private double searchCool, searchAge;
    private double graceT = 60;                                  // the first minute of a game: the Phantasm sleeps, so the controls can be practised

    // Frantic inner-monologue lines (Flight Response): one per scattered cabinet, in the order the player STARTS searching them
    // [LESSON: DSA | Array]
    // SEARCH_LINES stores indexed String data in a fixed-length array.
    private static final String[] SEARCH_LINES = {
        "If I stop, it'll catch up. I just need to find the key... I just have to keep moving, keep looking!",
        "More dust, more junk... Why is it never in the first place I look? Breathe, just breathe \u2014 no, there's no time to breathe!",
        "My hands won't stop shaking. If I keep my fingers busy, maybe I won't feel how close the dark is getting.",
        "Every second spent standing still feels like a death sentence. Come on... where is the lock? Where is the key?!",
        "Just one more... If this is empty, I have to run again. I can't let it corner me here. Please, let it be here..."
    };

    // [LESSON: DSA | HashSet]
    // Stores unique elements using hashing.
    private final Set<Cabinet> spokenCabinets = new HashSet<>();   // cabinets that already triggered their line
    private int searchLineIdx;
    // Each iron door has its own key: door #1 on a floor = bronze, door #2 = silver (id "floor:doorIndex")
    private final Set<String> heldKeys = new HashSet<>();      // keys the player is carrying right now
    private final Set<String> foundKeys = new HashSet<>();     // keys that already dropped (never removed)

    // [LESSON: DSA | Array]
    // keyImg stores indexed BufferedImage data in a fixed-length array.
    private final BufferedImage[] keyImg = new BufferedImage[2];   // 0 = bronze, 1 = silver
    private int keyPopupIdx;

    // [LESSON: DSA | Array]
    // keyPopupLines stores indexed String data in a fixed-length array.
    private String[] keyPopupLines = {"", ""};

    // [LESSON: DSA | IdentityHashMap]
    // Key-value collection comparing keys by object identity.
    private final Map<Cabinet, Integer> cabinetKey = new java.util.IdentityHashMap<>();   // which door's key a cabinet may hold
    private double keyPopupT;
    private int debugSizeCycle;

    // ---- ending of floor 1: the key-combo chase (starts when the silver key is found) ----
    private static final boolean CHASE_ENABLED = true;
    private static final double CHASE_DELAY = 2.5;     // seconds between finding the silver key and the Phantasm bursting in
    private ChaseScene chase;
    private int leapTriesSeen, leapHalf;
    private boolean leapIntro;                         // the opening lines are on screen: the keys wait until they are read

    // [LESSON: DSA | Array]
    // LEAP_INTRO stores indexed String data in a fixed-length array.
    private static final String[] LEAP_INTRO = {
        "The last gap... and not a single plank left.",
        "It's only two steps across. Two steps.",
        "...Why are my legs shaking?",
        "I've been afraid of heights since I was little. I always backed away.",
        "Not this time. Don't think. Don't look down. JUMP."};

    // [LESSON: DSA | Array]
    // LEAP_FAIL stores indexed String data in a fixed-length array.
    private static final String[] LEAP_FAIL = {
        "My legs won't move...", "Breathe. Just breathe.", "Come on... you can do this.",
        "Don't hesitate - the fear is only in my head.", "Again. This time I won't stop."};

    // [LESSON: DSA | Array]
    // LEAP_WIN stores indexed String data in a fixed-length array.
    private static final String[] LEAP_WIN = {
        "I did it. I actually jumped.", "The dark down there... it couldn't hold me.", "I'm not afraid anymore. Not of this."};
    private LeapScene leap;                           // floor 2: the leap of faith over the last gap (one plank short)
    private boolean chaseArmed, chaseDone;
    private double silverHeldT;
    private double chaseDelay;
    private State resumeState = State.PLAYING;         // where "ESC to resume" goes back to (PLAYING, or CHASE)

    public GamePanel(Runnable onExitToMenu) {
        this.onExitToMenu = onExitToMenu;
        pauseMenu.setStorylineUnlocked(StorylineRoll.isUnlocked());
        addMouseWheelListener(e -> { if (state == State.PAUSED) pauseMenu.scroll(e.getWheelRotation()); });
        setPreferredSize(new Dimension(SCREEN_W, SCREEN_H));
        setBackground(Color.BLACK);
        setDoubleBuffered(true);
        setFocusable(true);
        addKeyListener(keys);
        MouseAdapter mouse = new MouseAdapter() {
            @Override public void mouseMoved(MouseEvent e) {
                setMouse(e.getX(), e.getY());
                inv.mouseMoved(lx(e.getX()), ly(e.getY()), SCREEN_W, SCREEN_H);
                if (state == State.PAUSED) pauseMenu.mouseMoved(lx(e.getX()), ly(e.getY()), SCREEN_W, SCREEN_H);
            }
            @Override public void mouseDragged(MouseEvent e) {
                setMouse(e.getX(), e.getY());
            }
            @Override public void mousePressed(MouseEvent e) {
                if (state == State.PLAYING && SwingUtilities.isLeftMouseButton(e) && inv.mousePressed(lx(e.getX()), ly(e.getY()), SCREEN_W, SCREEN_H)) return;
                if (state == State.PAUSED && SwingUtilities.isLeftMouseButton(e)) pauseMenu.mousePressed(lx(e.getX()), ly(e.getY()), SCREEN_W, SCREEN_H);
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
        keyImg[0] = Cabinet.loadSprite("/assets/sprites/key_bronze.png");
        keyImg[1] = Cabinet.loadSprite("/assets/sprites/key_silver.png");
    }

    /** Called by main: what the pause menu's "Select Character" does (leave the game and show the Boy / Girl screen). */
    public void setOnSelectCharacter(Runnable r) { this.onSelectCharacter = r == null ? () -> { } : r; }

    // The game always draws in its logical 1000x650 space; the window may be bigger (maximised), so it is scaled to fit and centred.
    private volatile double viewScale = 1, viewOffX, viewOffY;
    private BufferedImage frameBuf;
    private long lastPaintNs;
    private int lx(int x) {
        return (int) Math.round((x - viewOffX) / viewScale);
    }
    private int ly(int y) {
        return (int) Math.round((y - viewOffY) / viewScale);
    }

    /** Mouse position in window pixels; converted to game space. */
    public void setMouse(int x, int y) {
        mouseX = lx(x);
        mouseY = ly(y);
        mouseSeen = true;
    }

    public void startGameThread() {
        if (running) return;
        running = true;
        loop = new Thread(this, "game-loop");
        loop.setDaemon(true);
        loop.start();
    }

    @Override public void run() {
        // One update per drawn frame with the real elapsed time (long frames are split so nothing tunnels through walls),
        // then a paced wait: this removes the stutter of "sometimes 0, sometimes 2 updates per frame".
        final long target = 1_000_000_000L / 60;
        long last = System.nanoTime();
        while (running) {
            long now = System.nanoTime();
            double acc = Math.min(0.1, (now - last) / 1e9);
            last = now;
            while (acc > 1e-6) { double s = acc > 0.024 ? 0.02 : acc; update(s); acc -= s; }     // never a tiny leftover step
            repaint();
            java.awt.Toolkit.getDefaultToolkit().sync();
            long spent = System.nanoTime() - now;
            long wait = target - spent;
            if (wait > 0) {
                try { Thread.sleep(wait / 1_000_000L, (int) (wait % 1_000_000L)); } catch (InterruptedException e) { return; }
            }
        }
    }

    // ---- autosave (see SaveGame): the checkpoints are the finished floors
    private Player.Survivor currentSurvivor;
    private int savedCheckpoint;

    /** CONTINUE: call right after startGame(). Puts the player where the saved checkpoint left off. */
    public void loadCheckpoint(int cp) {
        hearts = 3;
        lastHp = -1;
        chapterReached = 0;
        chaseDone = cp != 1;                                     // only the silver-key checkpoint still has the chase ahead
        chaseArmed = false;
        quest.restore(cp);
        dialogue.clear();
        if (cp == 1) {
            loadFloor1Chase();
        } else if (cp == 2) {
            Portal up = upStairs(maps.get(MapRegistry.FLOOR_1));
            goToMap(MapRegistry.FLOOR_2, up != null ? up.getArriveTile() : null);
        } else if (cp == 3) {
            PlankBridge pb = planks.get(MapRegistry.FLOOR_2);    // every gap but the last is bridged, you stand at the edge of the last one
            Point edge = pb == null ? null : pb.restoreBeforeLeap(maps.get(MapRegistry.FLOOR_2).getCollision());
            planksCarried = 0;
            goToMap(MapRegistry.FLOOR_2, edge);
        } else if (cp == 4) {
            goToMap(MapRegistry.LIBRARY, null);                  // the ladder at the start of the maze
        } else {
            if (lib != null) lib.restoreSolved();
            goToMap(MapRegistry.HOSPITAL, null);                 // the hospital: CONTINUE retries the run from the start
        }
        savedCheckpoint = cp;
        snapCamera();
        keys.clearPressed();
        ui.toast("Game loaded.");
    }

    /** Floor 1 checkpoint: the silver key is in your hands and the Phantasm is about to come, about 14 tiles from the stairs gate. */
    private void loadFloor1Chase() {
        GameMap map = maps.get(MapRegistry.FLOOR_1);
        CollisionMap col = map.getCollision();
        List<IronDoor> irons = ironDoors.getOrDefault(MapRegistry.FLOOR_1, Collections.<IronDoor>emptyList());
        Point spot = null;
        if (!irons.isEmpty()) {
            int last = irons.size() - 1, t = GameMap.TILE;
            IronDoor gate = irons.get(last);
            String id = keyId(MapRegistry.FLOOR_1, last);
            foundKeys.add(id);
            if (heldKeys.add(id)) player.addIronKey();           // the silver key
            Point goal = col.nearestFree((int) (gate.bounds.getCenterX() / t), (gate.bounds.y + gate.bounds.height) / t);

            // [LESSON: DSA | 2D array]
            // dist stores indexed int data in nested arrays.
            int[][] dist = col.distanceField(goal.x, goal.y);
            int bestScore = Integer.MIN_VALUE;
            for (int r = 0; r < col.getRows(); r++)
                for (int c = 0; c < col.getCols(); c++) {
                    int d = dist[r][c];
                    if (d < 10 || d > 20 || col.getDoorAt(c, r) != null) continue;
                    int score = -Math.abs(d - 14);
                    if (score > bestScore) { bestScore = score; spot = new Point(c, r); }
                }
            if (spot == null) spot = goal;
        }
        goToMap(MapRegistry.FLOOR_1, spot);
        armChase("loaded the silver-key checkpoint", CHASE_DELAY);
        dialogue.say("...The humming stopped.", "Something is breathing right behind me.");
    }

    /** Writes the autosave when a new checkpoint is reached (never lowers one). */
    private void saveCheckpoint(int cp) {
        if (currentSurvivor == null || cp <= savedCheckpoint) return;
        savedCheckpoint = cp;
        SaveGame.write(currentSurvivor.name(), cp);
        ui.toast("Progress saved.");
    }

    /** The checkpoints that follow the quest: floor 1 done (2), floor 2 done (4), the maze done (5). */
    private void autosave() {
        if (quest == null) return;
        int idx = quest.getIndex();
        saveCheckpoint(idx >= 8 ? 5 : idx >= 5 ? 4 : idx >= 1 ? 2 : 0);
    }

    public void startGame(Player.Survivor survivor) {
        currentSurvivor = survivor;
        hearts = 3;
        lastHp = -1;
        minimap.reset();
        chapterReached = 0;
        graceT = 60;
        searchCool = 0;
        autoSearch = false;
        savedCheckpoint = 0;
        MapRegistry newMaps = new MapRegistry(System.nanoTime());
        maps = newMaps;
        maps.switchTo(MapRegistry.FLOOR_1);
        Point a = maps.current().getArrival();
        player = new Player(survivor, a.x * GameMap.TILE + GameMap.TILE / 2.0, a.y * GameMap.TILE + GameMap.TILE - 6);
        hosp = new HospitalRun();
        HospitalRun.newGame();
        if (maps.has(MapRegistry.HOSPITAL)) hosp.attach(maps.get(MapRegistry.HOSPITAL).getCollision());
        for (int id = MapRegistry.FLOOR_1; id <= MapRegistry.LIBRARY; id++)
            if (maps.has(id)) ensureOneMonster(maps.get(id));
        for (int id = MapRegistry.FLOOR_1; id <= MapRegistry.LIBRARY; id++)
            if (maps.has(id)) for (Monster m : maps.get(id).getMonsters()) m.setTarget(player);
        cabinets.clear();
        ironDoors.clear();
        keysDropped.clear();
        planks.clear();
        scare.reset();
        autophobia.reset();
        footsteps.stop();
        scareCalm.clear();
        scared.clear();
        story.clear();
        lib = null;
        planksCarried = 0;
        batteriesCarried = 0;
        dec.reset();
        atmo.reset();
        batteryLowWarned = false;
        batteryDeadWarned = false;
        cabinetKey.clear();
        heldKeys.clear();
        foundKeys.clear();
        spokenCabinets.clear();
        searchLineIdx = 0;
        keyPopupT = 0;
        chase = null;
        leap = null;
        chaseArmed = false;
        chaseDone = false;
        resumeState = State.PLAYING;
        for (int id = MapRegistry.FLOOR_1; id <= MapRegistry.LIBRARY; id++)
            if (maps.has(id)) buildFloorObjects(id);
        aimAngle = Math.atan2(0, 1);
        mouseAim = false;
        Sound.preload("scream", "jumpscare_flashlight", "cabinet_crash", "hop_land", "hospital_beep");
        Autophobia.preload();
        dialogue.clear();
        quest = new SystemQuest(dialogue);
        noises.clear();
        threat = 0;
        gameOverDelay = 0;
        libScare.reset();
        snapCamera();
        keys.clearPressed();
        state = State.PLAYING;
    }

    private void ensureOneMonster(GameMap gm) {
        List<Monster> ms = gm.getMonsters();
        try {
            if (ms.size() > 1) ms.subList(1, ms.size()).clear();
            if (ms.isEmpty()) {
                CollisionMap col = gm.getCollision();
                Point a = gm.getArrival();
                col.setDoorsSolid(false);
                int[][] dist = col.distanceField(a.x, a.y);
                col.setDoorsSolid(true);
                List<Point> far = new ArrayList<>();
                for (int r = 0; r < col.getRows(); r++)
                    for (int c = 0; c < col.getCols(); c++)
                        if (dist[r][c] >= 15 && col.getDoorAt(c, r) == null) far.add(new Point(c, r));
                Point p = far.isEmpty() ? col.nearestFree(a.x + 8, a.y) : far.get(new java.util.Random().nextInt(far.size()));
                ms.add(new Monster.Crawler(p.x * GameMap.TILE + GameMap.TILE / 2.0, p.y * GameMap.TILE + GameMap.TILE / 2.0 + 6, System.nanoTime()));
            }
        } catch (UnsupportedOperationException ex) {
            System.err.println("[GamePanel] getMonsters() is read-only");
        }
    }

    /** Hand-placed cabinets (optional). Normally leave this empty: buildFloorObjects scatters random ones. */
    private List<Cabinet> placeCabinets(int floorId) {
        List<Cabinet> l = new ArrayList<>();
        // l.add(new Cabinet(col, row, widthTiles, heightTiles, Cabinet.Size.SMALL));
        return l;
    }

    private List<IronDoor> placeIronDoors(int floorId) {
        List<IronDoor> l = new ArrayList<>();
        if (floorId == MapRegistry.FLOOR_1) {
            l.add(new IronDoor(21, 64, false, 2, true, false));   // door #1 (BRONZE key): doorway of the pantry off the kitchen = cabinet storage room
            l.add(new IronDoor(32, 54, false, 8, true, false));   // door #2 (SILVER key): iron gate across the foot of the foyer staircase (stairs up to floor 2)
        }
        // Floor 2 has no iron doors and no cabinets: its only obstacle is the broken floor (see PlankBridge).
        return l;
    }

    private void buildFloorObjects(int id) {
        GameMap gm = maps.get(id);
        CollisionMap col = gm.getCollision();
        List<IronDoor> doors = placeIronDoors(id);
        orderDoorsByStairs(id, gm, doors);
        ironDoors.put(id, doors);
        if (!doors.isEmpty()) col.addDoors(doors);

        List<Cabinet> cabs = placeCabinets(id);
        for (Cabinet c : cabs) blockCabinet(col, c);
        if (!doors.isEmpty()) cabs.addAll(randomCabinets(gm, doors));
        cabinets.put(id, cabs);
        if (id == MapRegistry.FLOOR_2) {
            planks.put(id, new PlankBridge(gm, rng));                 // the broken floors are solid until bridged
            for (Monster m : gm.getMonsters()) {                       // a monster that spawned where the floor is now gone steps onto solid ground
                if (col.isSolidTile(m.getTileCol(), m.getTileRow())) {
                    Point np = col.nearestFree(m.getTileCol(), m.getTileRow());
                    m.setPosition(np.x * GameMap.TILE + GameMap.TILE / 2.0, np.y * GameMap.TILE + GameMap.TILE / 2.0 + 6);
                }
            }
        }

        // story items: music box, radio, satchel (+ the tape on floor 2) and spare batteries, scattered over the whole floor
        int[][] dist;
        List<Point> avoid = new ArrayList<>();
        if (id == MapRegistry.FLOOR_2) {
            PlankBridge pbi = planks.get(id);
            dist = pbi.itemSpots();
            avoid = pbi.loosePlankTiles();
        } else {
            Point a = gm.getArrival();
            col.setDoorsSolid(false);
            dist = col.distanceField(a.x, a.y);
            col.setDoorsSolid(true);
        }
        if (id == MapRegistry.LIBRARY) {                              // the maze puzzle: books, diary and vault sit in the dead ends
            lib = new LibraryPuzzle(rng);
            lib.attach(col);
            avoid = lib.spots();
        }
        story.put(id, new StoryItems(id, col, dist, avoid, id == MapRegistry.FLOOR_2, id == MapRegistry.FLOOR_2 ? 5 : 4, rng));
    }

    private static Portal upStairs(GameMap gm) {
        for (Portal p : gm.getPortals()) if (p.getTargetMapId() == MapRegistry.FLOOR_2) return p;
        return null;
    }

    /** Prints the stairs location and the key each iron door needs (door order = order in placeIronDoors). */
    private void orderDoorsByStairs(int floorId, GameMap gm, List<IronDoor> doors) {
        if (floorId != MapRegistry.FLOOR_1) return;
        Portal up = upStairs(gm);
        if (up != null) System.out.println("[GamePanel] stairs up are at tiles " + up.getZone().x + "," + up.getZone().y);
        int t = GameMap.TILE;
        for (int i = 0; i < doors.size(); i++)
            System.out.println("[GamePanel]   iron door #" + (i + 1) + " (" + keyName(i) + " key) at tile "
                    + doors.get(i).bounds.x / t + "," + doors.get(i).bounds.y / t);
    }

    // ------------------------------------------------------------ random cabinets (with collision)
    private static void blockCabinet(CollisionMap col, Cabinet c) {
        int t = GameMap.TILE;
        for (int r = c.bounds.y / t; r <= (c.bounds.y + c.bounds.height - 1) / t; r++)
            for (int cc = c.bounds.x / t; cc <= (c.bounds.x + c.bounds.width - 1) / t; cc++)
                col.setSolid(cc, r, true);
    }

    private Cabinet.Size randomSize() {
        double p = rng.nextDouble();
        return p < 0.50 ? Cabinet.Size.SMALL : p < 0.80 ? Cabinet.Size.MEDIUM : Cabinet.Size.LARGE;
    }

    /** Walkable tiles reachable from `start` (distance in tiles, -1 = unreachable). Tiles in `extra` count as walls. */
    private static int[][] flood(CollisionMap col, Point start, boolean[][] extra) {
        int rows = col.getRows(), cols = col.getCols();

        // [LESSON: DSA | 2D array]
        // d stores indexed int data in nested arrays.
        int[][] d = new int[rows][cols];
        for (int[] row : d) java.util.Arrays.fill(row, -1);
        if (col.isSolidTile(start.x, start.y) || extra[start.y][start.x]) return d;

        // [LESSON: DSA | ArrayDeque]
        // Deque supporting efficient insertion and removal at either end.
        java.util.ArrayDeque<int[]> q = new java.util.ArrayDeque<>();
        d[start.y][start.x] = 0;
        q.add(new int[] {start.x, start.y});

        // [LESSON: DSA | Array]
        // dx stores indexed int data in a fixed-length array.
        int[] dx = {1, -1, 0, 0}, dy = {0, 0, 1, -1};
        while (!q.isEmpty()) {
            // [LESSON: DSA | Array]
            // cur stores indexed int data in a fixed-length array.
            int[] cur = q.poll();
            for (int k = 0; k < 4; k++) {
                int nx = cur[0] + dx[k], ny = cur[1] + dy[k];
                if (col.isSolidTile(nx, ny) || extra[ny][nx] || d[ny][nx] != -1) continue;
                d[ny][nx] = d[cur[1]][cur[0]] + 1;
                q.add(new int[] {nx, ny});
            }
        }
        return d;
    }

    private static int countReach(int[][] d) {
        int n = 0;
        for (int[] row : d) for (int v : row) if (v >= 0) n++;
        return n;
    }

    /** Wall mask for iron doors number `from` and up (those with a lower number are treated as already open). */
    private static boolean[][] ironMask(List<IronDoor> irons, int from, int cols, int rows) {
        // [LESSON: DSA | 2D array]
        // m stores indexed boolean data in nested arrays.
        boolean[][] m = new boolean[rows][cols];
        int t = GameMap.TILE;
        for (int i = from; i < irons.size(); i++) {
            IronDoor d = irons.get(i);
            for (int r = d.bounds.y / t; r <= (d.bounds.y + d.bounds.height - 1) / t; r++)
                for (int c = d.bounds.x / t; c <= (d.bounds.x + d.bounds.width - 1) / t; c++)
                    if (c >= 0 && r >= 0 && c < cols && r < rows) m[r][c] = true;
        }
        return m;
    }

    /** The zone arrays of one floor: reach[j] = tiles reachable while iron doors j.. are locked, count[j] = how many. */
    private static final class Zones {
        // [LESSON: DSA | 3D array]
        // reach stores indexed int data in nested arrays.
        int[][][] reach;

        // [LESSON: DSA | Array]
        // count stores indexed int data in a fixed-length array.
        int[] count;
    }

    private static int cabW(Cabinet.Size size) {
        return size == Cabinet.Size.SMALL ? 1 : 2;
    }
    private static int cabH(Cabinet.Size size) {
        return size == Cabinet.Size.LARGE ? 3 : size == Cabinet.Size.MEDIUM ? 2 : 1;
    }

    /**
     * Key k opens iron door k and is hidden in the zone just BEHIND door k-1:
     *   key 0 (bronze): cabinets scattered on the part of the floor you can reach with no key,
     *   key 1 (silver): ONE big wardrobe inside the storage room behind door 0; it is the only cabinet there, so it always has the key.
     * Scattered cabinets stand against a wall with room in front, keep a 1-tile gap from each other, stay away from doors /
     * stairs / the arrival point / monsters, and never cut a zone in two. Their tiles become solid (collision).
     * The storage cabinet is searched for EVERY free spot of the room (not random tries), so it is always placed.
     */
    private List<Cabinet> randomCabinets(GameMap gm, List<IronDoor> irons) {
        List<Cabinet> out = new ArrayList<>();
        CollisionMap col = gm.getCollision();
        int cols = col.getCols(), rows = col.getRows(), n = irons.size();
        Point arrive = gm.getArrival();
        col.setDoorsSolid(false);                                   // wooden doors can be opened: treat them as passable
        try {
            Zones z = new Zones();
            z.reach = new int[n + 1][][];
            z.count = new int[n + 1];
            for (int j = 0; j <= n; j++) {
                z.reach[j] = flood(col, arrive, ironMask(irons, j, cols, rows));
                z.count[j] = countReach(z.reach[j]);
            }
            for (int k = 0; k < n; k++) {
                int want = k == 0 ? KEY0_CABINETS : STORAGE_CABINETS, placed = 0;
                if (k == 0) {
                    for (int tries = 0; placed < want && tries < 6000; tries++) {
                        Cabinet.Size size = randomSize();
                        int w = cabW(size), h = cabH(size);
                        if (cols - w - 1 < 2 || rows - h - 2 < 2) continue;
                        int c = 1 + rng.nextInt(cols - w - 1), r = 1 + rng.nextInt(rows - h - 2);
                        if (tryPlace(gm, col, irons, arrive, z, out, k, size, c, r, true)) placed++;
                    }
                } else {
                    // [LESSON: DSA | Array]
                    // order stores indexed Size data in a fixed-length array.
                    Cabinet.Size[] order = {Cabinet.Size.LARGE, Cabinet.Size.MEDIUM, Cabinet.Size.SMALL};
                    for (int pass = 0; pass < 2 && placed < want; pass++) {          // pass 0: against a wall; pass 1: anywhere free
                        for (Cabinet.Size size : order) {
                            if (placed >= want) break;
                            int w = cabW(size), h = cabH(size);
                            List<int[]> spots = new ArrayList<>();
                            for (int r = 1; r < rows - h - 1; r++)
                                for (int c = 1; c < cols - w; c++) spots.add(new int[] {c, r});
                            java.util.Collections.shuffle(spots, rng);
                            for (int[] sp : spots)
                                if (tryPlace(gm, col, irons, arrive, z, out, k, size, sp[0], sp[1], pass == 0)) { placed++; break; }
                        }
                    }
                }
                System.out.println("[GamePanel] " + gm.getName() + ": " + placed + "/" + want + " cabinet(s) hold the "
                        + keyName(k) + " key" + (k > 0 ? " (storage room behind iron door #" + k + ")" : ""));
            }
        } finally {
            col.setDoorsSolid(true);
        }
        return out;
    }

    /** Tries one cabinet spot for key k. On success its tiles are solid and it is added to `out`. */
    private boolean tryPlace(GameMap gm, CollisionMap col, List<IronDoor> irons, Point arrive, Zones z, List<Cabinet> out,
                             int k, Cabinet.Size size, int c, int r, boolean strict) {
        int cols = col.getCols(), rows = col.getRows(), n = irons.size();
        int w = cabW(size), h = cabH(size);
        if (!cabinetSpotOk(gm, col, z.reach, k, out, irons, arrive, c, r, w, h, strict)) return false;
        for (int rr = r; rr < r + h; rr++) for (int cc = c; cc < c + w; cc++) col.setSolid(cc, rr, true);
        int fp = w * h;

        // [LESSON: DSA | 3D array]
        // after stores indexed int data in nested arrays.
        int[][][] after = new int[n + 1][][];
        boolean fine = true;
        for (int j = 0; j <= n && fine; j++) {
            after[j] = flood(col, arrive, ironMask(irons, j, cols, rows));
            if (countReach(after[j]) != z.count[j] - (j >= k ? fp : 0)) fine = false;       // it would wall something off
        }
        if (!fine) {
            for (int rr = r; rr < r + h; rr++) for (int cc = c; cc < c + w; cc++) col.setSolid(cc, rr, false);
            return false;
        }
        z.reach = after;
        for (int j = k; j <= n; j++) z.count[j] -= fp;
        Cabinet cab = new Cabinet(c, r, w, h, size);
        out.add(cab);
        cabinetKey.put(cab, k);
        return true;
    }

    private boolean cabinetSpotOk(GameMap gm, CollisionMap col, int[][][] reach, int k, List<Cabinet> placed,
                                  List<IronDoor> irons, Point arrive, int c, int r, int w, int h, boolean strict) {
        int t = GameMap.TILE;
        for (int cc = c; cc < c + w; cc++) {
            for (int rr = r; rr < r + h; rr++) {                    // the spot itself: free, not a doorway, inside key k's zone
                if (col.isSolidTile(cc, rr) || col.getDoorAt(cc, rr) != null || reach[k][rr][cc] < 0) return false;
                if (k > 0 && reach[k - 1][rr][cc] >= 0) return false;
            }
            if (strict && (!col.isSolidTile(cc, r - 1) || col.getDoorAt(cc, r - 1) != null)) return false;   // wall behind
            if (col.isSolidTile(cc, r + h) || col.getDoorAt(cc, r + h) != null || reach[k][r + h][cc] < 0)
                return false;                                       // room to stand in front
        }
        Rectangle fp = new Rectangle(c * t, r * t, w * t, h * t);
        Rectangle gap = new Rectangle(fp);
        gap.grow(t, t);
        for (Cabinet o : placed) if (gap.intersects(o.bounds)) return false;
        if (Math.abs(arrive.x - (c + w / 2)) + Math.abs(arrive.y - (r + h / 2)) < 5) return false;
        Rectangle wide = new Rectangle(fp);
        int margin = strict ? 2 : 1;
        wide.grow(margin * t, margin * t);
        for (WoodenDoor d : gm.getDoors()) if (wide.intersects(d.bounds)) return false;
        for (IronDoor d : irons) if (wide.intersects(d.bounds)) return false;
        for (Portal p : gm.getPortals()) {
            int zx = p.getZone().x * t, zy = p.getZone().y * t, zw = p.getZone().width * t, zh = p.getZone().height * t;
            if (wide.intersects(zx, zy, zw, zh)) return false;
        }
        for (Monster m : gm.getMonsters()) if (wide.contains(m.getX(), m.getY())) return false;
        return true;
    }

    private static String keyId(int floor, int doorIndex) {
        return floor + ":" + doorIndex;
    }
    private static String keyName(int doorIndex) {
        return doorIndex % 2 == 0 ? "Bronze" : "Silver";
    }

    /** First door on this floor whose key has not dropped yet, or -1 when every key is already out there. */
    private int nextMissingKey(int floor, int doorsOnFloor) {
        for (int i = 0; i < doorsOnFloor; i++) if (!foundKeys.contains(keyId(floor, i))) return i;
        return -1;
    }

    private boolean hasKeyFor(IronDoor d) {
        int floor = maps.getCurrentId();
        int idx = ironDoors.getOrDefault(floor, Collections.<IronDoor>emptyList()).indexOf(d);
        return idx >= 0 && heldKeys.contains(keyId(floor, idx));
    }

    /** Hold-E just started on a cabinet: the first time, the protagonist panics out loud (5 lines, escalating cabinet by cabinet). */
    private void onSearchStart(Cabinet c) {
        Integer ki = cabinetKey.get(c);
        if (ki == null || ki != 0) return;                               // only the scattered cabinets, not the storage-room wardrobe
        if (!spokenCabinets.add(c) || searchLineIdx >= SEARCH_LINES.length) return;   // one line per cabinet, never repeated
        dialogue.say(SEARCH_LINES[searchLineIdx++]);
    }

    private void finishSearch(int floor, List<Cabinet> cabs, Cabinet c) {
        boolean rush = dec.finishSearchWasRush();
        if (maps.getCurrentId() != MapRegistry.HOSPITAL && !autophobia.active() && huntTimer <= 0 && rng.nextDouble() < CABINET_SCARE_CHANCE)
            autophobiaFromCabinet();                         // sometimes something is waiting inside
        dec.searchStop();
        searchTarget = null;
        Integer ki = cabinetKey.get(c);
        int idx = ki == null ? -1 : ki;                              // -1 = a plain cabinet that holds nothing
        boolean missing = idx >= 0 && !foundKeys.contains(keyId(floor, idx));
        int remaining = 0;
        for (Cabinet o : cabs) if (o != c && !o.isSearched() && ki != null && ki.equals(cabinetKey.get(o))) remaining++;
        boolean pity = missing && remaining == 0 && (GUARANTEE_KEY || idx > 0);   // last cabinet of its group (the storage-room one: always)
        boolean rolled = c.complete(rng, pity);
        if (rolled && missing && rush && dec.rushedMiss(pity)) rolled = false;      // rushed: it slipped past you (the cabinet stays empty)
        if (rolled && missing) {
            keysDropped.merge(floor, 1, Integer::sum);
            String id = keyId(floor, idx);
            foundKeys.add(id);
            heldKeys.add(id);
            player.addIronKey();
            keyPopupIdx = idx;
            keyPopupLines = keyHint(floor, idx);
            keyPopupT = 3.0;
            ui.toast("Found the " + keyName(idx) + " Iron Key!");
            int gates = ironDoors.getOrDefault(floor, Collections.<IronDoor>emptyList()).size();
            if (CHASE_ENABLED && !chaseDone && floor == MapRegistry.FLOOR_1 && gates > 1 && idx == gates - 1) {   // the last key of floor 1
                saveCheckpoint(1);                                       // the silver key: if the chase is failed, CONTINUE starts it again
                armChase("last key of floor 1 found", CHASE_DELAY);
                dialogue.say("...The humming stopped.", "Something is breathing right behind me.");
            }
        } else if (!rush && dec.carefulBonus()) {
            batteriesCarried++;
            ui.toast("Careful search: a spare battery behind the back panel (" + batteriesCarried + ").");
        } else {
            ui.toast("Nothing useful in the " + c.getLabel() + ".");
        }
    }

    /** Two short lines for the "key found" card. */
    private String[] keyHint(int floor, int idx) {
        int last = ironDoors.getOrDefault(floor, Collections.<IronDoor>emptyList()).size() - 1;
        if (floor == MapRegistry.FLOOR_1 && idx == 0) return new String[] {"Opens the storage room.", "Its cabinets hold the next key."};
        if (floor == MapRegistry.FLOOR_1 && idx == last) return new String[] {"Opens the stairs up", "to the 2nd floor."};
        return new String[] {"Opens iron door #" + (idx + 1), "on this floor."};
    }

    /** Name of the key that opens the stairs gate (the last iron door of floor 1). */
    private String stairsKeyName() {
        return keyName(Math.max(0, ironDoors.getOrDefault(MapRegistry.FLOOR_1, Collections.<IronDoor>emptyList()).size() - 1));
    }

    /** The stairs up to floor 2 stay locked until the last iron door of floor 1 (the silver one) has been opened. */
    private boolean stairsLocked(Portal portal) {
        if (isHatch(portal)) return !quest.hasFlag("tape_found");     // the hatch of floor 2 opens once the tape recording has been found
        if (maps.getCurrentId() != MapRegistry.FLOOR_1 || portal.getTargetMapId() != MapRegistry.FLOOR_2) return false;
        List<IronDoor> l = ironDoors.getOrDefault(MapRegistry.FLOOR_1, Collections.<IronDoor>emptyList());
        return !l.isEmpty() && l.get(l.size() - 1).isLocked();
    }

    private IronDoor nearestIronDoor(List<IronDoor> irons) {
        IronDoor best = null;
        double bd = Double.MAX_VALUE;
        Rectangle2D box = player.getHitbox();
        for (IronDoor d : irons) {
            if (!d.inReach(box, DOOR_REACH)) continue;
            double dist = Math.hypot(d.bounds.getCenterX() - box.getCenterX(), d.bounds.getCenterY() - box.getCenterY());
            if (dist < bd) { bd = dist; best = d; }
        }
        return best;
    }

    private void useIronDoor(IronDoor d) {
        int floor = maps.getCurrentId();
        List<IronDoor> all = ironDoors.getOrDefault(floor, Collections.<IronDoor>emptyList());
        if (CHASE_ENABLED && floor == MapRegistry.FLOOR_1 && !chaseDone && chase == null && !all.isEmpty()
                && d == all.get(all.size() - 1) && d.isLocked() && hasKeyFor(d)) {
            if (!chaseArmed) {                                        // the gate to the stairs: the Phantasm comes first
                armChase("stairs gate used with the silver key", 0.5);
                dialogue.clear();
                dialogue.say("The key turns... and the humming stops.", "Something is behind me.");
            }
            return;
        }
        int idx = ironDoors.getOrDefault(floor, Collections.<IronDoor>emptyList()).indexOf(d);
        switch (d.interact(player.getHitbox(), DOOR_REACH, hasKeyFor(d))) {
            case LOCKED:   ui.toast("Locked. Requires the " + keyName(Math.max(0, idx)) + " Key."); break;
            case UNLOCKED:
                if (IRON_KEY_CONSUMED) { heldKeys.remove(keyId(floor, idx)); player.useIronKey(); }
                ui.toast("Unlocked with the " + keyName(Math.max(0, idx)) + " Iron Key.");
                break;
            case BLOCKED:  ui.toast("Something is in the way."); break;
            default:
        }
    }

    /** The ladder hatch of floor 2 (it stays shut until the tape recording is found). */
    private boolean isHatch(Portal p) {
        return maps.getCurrentId() == MapRegistry.FLOOR_2 && p.getTargetMapId() == MapRegistry.LIBRARY;
    }

    /** E on a story item: its sound, the noise it makes, its lines of dialogue, and what it gives you. */
    private void useStoryItem(StoryItems.Use u) {
        if (Decisions.isLure(u.kind)) {                              // music box / radio: E starts it right here (one at a time, with a pause between)
            if (dec.startLure(u.kind, u.sound, u.volume, player.getX(), player.getY(), maps.getCurrentId())) {
                dialogue.clear();
                if (u.lines.length > 0) dialogue.say(u.lines);
            }
            return;
        }
        if (u.sound != null) { Sound.play(u.sound, u.volume); gateAudio = Math.max(gateAudio, InteractionGate.seconds(u.sound, 0)); }
        if (u.noiseTiles > 0) {                                      // a music box or a radio is loud: it hears
            Noise nz = new Noise(player.getX(), player.getY(), u.noiseTiles * GameMap.TILE);
            noises.add(nz);
            for (Monster m : maps.current().getMonsters()) if (m.isAlive() && nz.reaches(m.getX(), m.getY())) m.hear(nz);
        }
        if (u.kind == StoryItems.Kind.BATTERY) {
            batteriesCarried++;
            ui.toast("Picked up a battery (" + batteriesCarried + "). Use it once the flashlight dies (F or Q).");
            return;
        }
        if (u.kind == StoryItems.Kind.TAPE) {
            quest.setFlag("tape_found");
            ui.toast("You found the tape recording.");
        }
        dialogue.clear();
        if (u.lines.length > 0) dialogue.say(u.lines);
    }

    private boolean interactBlocked(GameMap map, List<IronDoor> irons) {
        return map.portalAt(player.getHitbox()) != null || nearestIronDoor(irons) != null
                || map.doorPrompt(player.getHitbox(), DOOR_REACH) != null
                || (story.get(maps.getCurrentId()) != null && story.get(maps.getCurrentId()).hasTarget())
                || (lib != null && maps.getCurrentId() == MapRegistry.LIBRARY && lib.hasTarget());
    }

    /** Identity of whatever E would act on right now (null = nothing). Sets gateSpeaks for objects that talk. */
    private String gateKey(GameMap map) {
        gateSpeaks = false;
        int floor = maps.getCurrentId();
        Portal p = map.portalAt(player.getHitbox());
        if (p != null) return "portal:" + floor + ">" + p.getTargetMapId();
        List<IronDoor> irons = ironDoors.getOrDefault(floor, Collections.<IronDoor>emptyList());
        IronDoor d = nearestIronDoor(irons);
        if (d != null) return "iron:" + floor + ":" + irons.indexOf(d);
        if (map.doorPrompt(player.getHitbox(), DOOR_REACH) != null) return "door:" + floor;
        StoryItems sti = story.get(floor);
        if (sti != null && sti.targetKey() != null) { gateSpeaks = true; return sti.targetKey(); }
        if (lib != null && floor == MapRegistry.LIBRARY && lib.targetKey() != null) { gateSpeaks = true; return lib.targetKey(); }
        PlankBridge pb = planks.get(floor);
        if (pb != null && pb.hasTarget(player, map.getCollision())) return "plank:" + floor;
        return null;
    }

    private String interactPrompt(GameMap map) {
        if (maps.getCurrentId() == MapRegistry.HOSPITAL && hosp.active() && hosp.prompt() != null) return hosp.prompt();
        String gk = gateKey(map);
        if (gk != null && !gate.promptReady(gk, gateSpeaks)) return null;     // its sound / dialogue is still playing
        Portal p = map.portalAt(player.getHitbox());
        IronDoor d = nearestIronDoor(ironDoors.getOrDefault(maps.getCurrentId(), Collections.<IronDoor>emptyList()));
        if (p != null && !stairsLocked(p)) return p.getPrompt();
        if (d != null) {
            if (d.isLocked() && !hasKeyFor(d)) {                       // name the key this particular door needs
                int idx = ironDoors.getOrDefault(maps.getCurrentId(), Collections.<IronDoor>emptyList()).indexOf(d);
                return "Locked (Requires " + keyName(Math.max(0, idx)) + " Key)";
            }
            return d.getPrompt(hasKeyFor(d));
        }
        if (p != null) return isHatch(p) ? "Stuck (find the tape recording first)" : "Locked (Requires " + stairsKeyName() + " Key)";
        String dp = map.doorPrompt(player.getHitbox(), DOOR_REACH);
        if (dp != null) return dp;
        StoryItems sti = story.get(maps.getCurrentId());
        if (sti != null && sti.prompt() != null) return sti.prompt();
        if (lib != null && maps.getCurrentId() == MapRegistry.LIBRARY && lib.prompt() != null) return lib.prompt();
        PlankBridge pb = planks.get(maps.getCurrentId());
        if (pb != null) {
            String ps = pb.prompt(player, map.getCollision(), planksCarried);
            if (ps != null) return ps;
        }
        if (nearCabinet != null) return dec.searchPrompt(nearCabinet.getLabel());
        if (hideSpot != null) return dec.hidePrompt(hideSpot);
        return null;
    }

    private UI.Progress progress() {
        UI.Progress p = new UI.Progress();
        int floor = maps.getCurrentId();
        int doorsHere = ironDoors.getOrDefault(floor, Collections.<IronDoor>emptyList()).size();
        int group = -1;                                              // count only the cabinets of the next key still to find
        for (int i = 0; i < doorsHere && group < 0; i++) if (!foundKeys.contains(keyId(floor, i))) group = i;
        for (Cabinet c : cabinets.getOrDefault(floor, Collections.<Cabinet>emptyList())) {
            Integer ki = cabinetKey.get(c);
            if (group >= 0 && (ki == null || ki.intValue() != group)) continue;
            p.cabinetsTotal++;
            if (c.isSearched()) p.cabinetsSearched++;
        }
        for (IronDoor d : ironDoors.getOrDefault(floor, Collections.<IronDoor>emptyList())) {
            if (d.isLocked()) p.lockedDoors++; else p.unlockedDoors++;
        }
        p.ironKeys = player.getIronKeys();
        p.baseObjective = quest.getObjective();
        PlankBridge pbq = planks.get(floor);
        if (pbq != null && !pbq.allCrossed()) p.baseObjective += "  [gaps " + pbq.crossedCount() + "/" + pbq.holeCount() + "]";
        return p;
    }

    private boolean beamHits(Monster m, CollisionMap col) {
        if (!m.isAlive() || !m.canBeLit()) return false;
        double dx = m.getX() - lightX, dy = (m.getY() - 14) - lightY;
        double dist = Math.hypot(dx, dy);
        if (dist > BEAM_RANGE) return false;
        if (dist > 1) {
            double diff = Math.abs(Math.IEEEremainder(Math.atan2(dy, dx) - aimAngle, 2 * Math.PI));
            if (diff > BEAM_HALF_ANGLE + Math.atan2(18, dist)) return false;
            for (double d = 10; d < dist; d += 10)
                if (col.isSolidPixel(lightX + dx / dist * d, lightY + dy / dist * d)) return false;
        }
        return true;
    }

    private void debugPlaceCabinet(int floor) {
        int c = (int) (player.getX() / GameMap.TILE), r = (int) (player.getY() / GameMap.TILE) + 1;

        // [LESSON: DSA | Array]
        // sizes stores indexed Size data in a fixed-length array.
        Cabinet.Size[] sizes = Cabinet.Size.values();
        Cabinet.Size sz = sizes[debugSizeCycle++ % sizes.length];
        Cabinet nc = new Cabinet(c, r, 1, 1, sz);
        cabinets.computeIfAbsent(floor, k -> new ArrayList<>()).add(nc);
        blockCabinet(maps.get(floor).getCollision(), nc);
        System.out.println("cabinets.add(new Cabinet(" + c + ", " + r + ", 1, 1, Cabinet.Size." + sz + "));");
    }

    private void debugPlaceIronDoor(int floor) {
        int c = (int) (player.getX() / GameMap.TILE), r = (int) (player.getY() / GameMap.TILE) + 1;
        IronDoor d = new IronDoor(c, r, false, 2, true, false);
        ironDoors.computeIfAbsent(floor, k -> new ArrayList<>()).add(d);
        GameMap gm = maps.get(floor);
        gm.getCollision().addDoors(java.util.Collections.singletonList(d));
        System.out.println("ironDoors.add(new IronDoor(" + c + ", " + r + ", false, 2, true, false));");
    }

    private void goToMap(int id, Point arriveTile) {
        hearts = 3;
        lastHp = -1;                                  // a new map: the hearts are full again
        maps.switchTo(id);
        GameMap map = maps.current();
        Point a = arriveTile != null ? map.getCollision().nearestFree(arriveTile.x, arriveTile.y) : map.getArrival();
        player.setPosition(a.x * GameMap.TILE + GameMap.TILE / 2.0, a.y * GameMap.TILE + GameMap.TILE - 6);
        noises.clear();
        if (searchTarget != null) { searchTarget.cancel(); searchTarget = null; } autoSearch = false;
        if (id == MapRegistry.HOSPITAL) hosp.begin(hospHost, player.getX(), player.getY());     // fake awakening, then the run
        snapCamera();
    }

    public void update(double dt) {
        clock += dt;
        lighting.update(dt);
        State s = state;
        if (s == State.PAUSED && lastState != State.PAUSED) pauseMenu.open();      // the pause screen just opened: start on Resume
        lastState = s;
        if (s == State.INACTIVE) return;
        if (roll.active() && !rollMusic) { rollMusic = true; BackGroundMusic.setVolume(0.75f); BackGroundMusic.play("/assets/audio/storyline_music.wav"); }
        if (!roll.active() && rollMusic) {                                    // the roll is over (or skipped): its music goes, the game's own comes back if the game goes on
            rollMusic = false;
            BackGroundMusic.stop();
            BackGroundMusic.setVolume(0.6f);
            if (state != State.ESCAPED) BackGroundMusic.play("/assets/audio/ambient_wind.wav");
        }
        if (roll.active()) {                                                  // the storyline roll: nothing else runs under it
            footsteps.stop();
            roll.update(dt);
            if (keys.consume(KeyEvent.VK_ENTER) | keys.consume(KeyEvent.VK_SPACE) | keys.consume(KeyEvent.VK_ESCAPE)) roll.skip();
            return;
        }
        dialogue.update(dt);
        gate.tick(dt, dialogue.isActive());
        transition.update(dt);
        if ((s == State.PLAYING || s == State.CHASE) && player != null)
            footsteps.update(dt, player.getX(), player.getY(), player.isRunning(), player.isCrouching(), player.isAlive());
        else footsteps.stop();
        if (s == State.PLAYING || s == State.CHASE || s == State.LEAP) updateScare(dt);
        switch (s) {
            case PLAYING: updatePlaying(dt); break;
            case CHASE: updateChase(dt); break;
            case LEAP: updateLeap(dt); break;
            case PAUSED:
                for (int kc : PAUSE_KEYS) if (keys.consume(kc)) pauseMenu.keyPressed(kc);
                if (keys.consume(KeyEvent.VK_ESCAPE) && !pauseMenu.keyPressed(KeyEvent.VK_ESCAPE)) resumeGame();   // ESC first closes the controls guide
                PauseMenu.Action pa = pendingPause;
                pendingPause = null;
                if (pa != null && state == State.PAUSED) doPauseAction(pa);
                break;
            case GAME_OVER:
            case ESCAPED:
                if (keys.consume(KeyEvent.VK_ENTER)) leaveToMenu();
                break;
            default:
        }
        updateHearts(s, dt);
        if ((s == State.PLAYING || s == State.CHASE || s == State.LEAP) && player.isAlive() && maps.getCurrentId() != MapRegistry.HOSPITAL)
            minimap.update(dt, maps.getCurrentId(), maps.current().getCollision(), (int) (player.getX() / GameMap.TILE), (int) (player.getY() / GameMap.TILE));
    }

    /** Every damage event costs one heart (health is put back after it); the last heart means the next hit kills. */
    private void updateHearts(State s, double dt) {
        if (player == null || !(s == State.PLAYING || s == State.CHASE || s == State.LEAP)) return;
        if (!player.isAlive()) { lastHp = -1; return; }
        int max = player.getMaxHealth(), hp = player.getHealth();
        if (maps.getCurrentId() == MapRegistry.HOSPITAL) { lastHp = hp; hearts = 3; }
        else {
            if (lastHp > 0 && hp > 0 && hp < lastHp) {               // a hit
                hearts--;
                if (hearts <= 0) { hearts = 0; Decisions.setHealth(player, 0); ui.toast("No hearts left."); }
                else { Decisions.setHealth(player, max); ui.toast(hearts == 1 ? "One heart left!" : "A heart was lost (" + hearts + " left)."); }
                hp = player.getHealth();
            }
            lastHp = player.isAlive() ? hp : -1;
            atmo.overrideHp(hearts / 3.0);
        }
        if (player.isFlashlightOn() && player.getBattery() > 0.5) StoryItems.drainBattery(player, EXTRA_DRAIN * dt);   // the light burns a little faster
    }

    // ---- HUD art (src/assets/ui/): heart_full / heart_empty, bar_frame + bar_fill_blue / yellow / red
    private final BufferedImage imgHeartFull = loadUi("heart_full"), imgHeartEmpty = loadUi("heart_empty"), imgBarFrame = loadUi("bar_frame"),
            imgFillBlue = loadUi("bar_fill_blue"), imgFillYellow = loadUi("bar_fill_yellow"), imgFillRed = loadUi("bar_fill_red");
    private static final int BAR_W = 1768, BAR_H = 278, BAR_IX = 239, BAR_IY = 85, BAR_IW = 1420, BAR_IH = 103;   // frame size and its inner (fill) area in pixels

    private static BufferedImage loadUi(String name) {
        try (java.io.InputStream in = GamePanel.class.getResourceAsStream("/assets/ui/" + name + ".png")) {
            if (in != null) return javax.imageio.ImageIO.read(in);
        } catch (Exception e) { /* fall through */ }
        System.err.println("[HUD] /assets/ui/" + name + ".png missing (put it in src/assets/ui/); using a plain bar");
        return null;
    }

    /** A rusty frame with a coloured fill showing the fraction. Falls back to the plain bar when the art is missing. */
    private void imgBar(Graphics2D g, int x, int y, int w, double frac, BufferedImage fill, String label, Color plain) {
        frac = Math.max(0, Math.min(1, frac));
        if (imgBarFrame == null || fill == null) { bar(g, x, y + 4, w - 20, frac, new Color(30, 30, 30), plain, label); return; }
        double k = w / (double) BAR_W;
        int h = (int) (BAR_H * k), ix = x + (int) (BAR_IX * k), iy = y + (int) (BAR_IY * k), iw = (int) (BAR_IW * k), ih = (int) (BAR_IH * k);
        Object ip = g.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(imgBarFrame, x, y, w, h, null);
        int fw = (int) (iw * frac);
        if (fw > 0) g.drawImage(fill, ix, iy, ix + fw, iy + ih, 0, 0, Math.max(1, (int) (fill.getWidth() * frac)), fill.getHeight(), null);
        g.setFont(smallFont.deriveFont(12f));                                       // label centred in the bar's inner area
        FontMetrics lf = g.getFontMetrics();
        int lx = ix + (iw - lf.stringWidth(label)) / 2, ly = iy + (ih + lf.getAscent() - lf.getDescent()) / 2;
        g.setColor(new Color(0, 0, 0, 230));
        g.drawString(label, lx + 1, ly + 1);
        g.setColor(Color.WHITE);
        g.drawString(label, lx, ly);
        if (ip != null) g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, ip);
    }

    private void drawHeart(Graphics2D g, double x, double y, double s, boolean full) {
        java.awt.geom.Path2D.Double p = new java.awt.geom.Path2D.Double();
        p.moveTo(x + s / 2, y + s * 0.95);
        p.curveTo(x - s * 0.2, y + s * 0.45, x + s * 0.02, y - s * 0.12, x + s / 2, y + s * 0.28);
        p.curveTo(x + s * 0.98, y - s * 0.12, x + s * 1.2, y + s * 0.45, x + s / 2, y + s * 0.95);
        p.closePath();
        Object aa = g.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        if (full) { g.setColor(new Color(200, 32, 38)); g.fill(p); g.setColor(new Color(255, 120, 120, 150)); g.fill(new java.awt.geom.Ellipse2D.Double(x + s * 0.18, y + s * 0.14, s * 0.18, s * 0.14)); }
        else { g.setColor(new Color(40, 14, 16)); g.fill(p); }
        g.setColor(full ? new Color(90, 8, 12) : new Color(110, 40, 44));
        g.setStroke(new BasicStroke(1.6f));
        g.draw(p);
        if (aa != null) g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, aa);
    }

    /**
     * The ghost face: the moment a monster that is hunting you gets within SCARE_RANGE, it shows at once (see ScareFace).
     * Each monster does it only ONCE; it can do it again only after it has lost you (not hunting for CALM_TIME seconds),
     * i.e. when it comes for you again as a fresh encounter.
     */
    private static final double SCARE_RANGE = 6.0 * GameMap.TILE, CALM_TIME = 8.0;
    private final Map<Monster, Double> scareCalm = new java.util.IdentityHashMap<>();   // monster -> seconds since it stopped hunting

    // [LESSON: DSA | Identity-based Set]
    // Stores unique object references using identity rather than value equality.
    private final Set<Monster> scared = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Monster, Boolean>());

    private void updateScare(double dt) {
        scare.update(dt);
        GameMap gm = maps.current();
        if (gm == null || player == null || !player.isAlive()) return;
        if (maps.getCurrentId() == MapRegistry.HOSPITAL && hosp.pollScare()) scare.trigger();     // the hospital Phantasm is not a Monster
        for (Monster m : gm.getMonsters()) {
            if (!m.isAlive()) continue;
            boolean hunting = !m.isStunned() && m.getThreat() >= 0.9;
            if (!hunting) {
                double calm = scareCalm.merge(m, dt, Double::sum);
                if (calm >= CALM_TIME) scared.remove(m);                              // it lost you: the next time it finds you counts again
                continue;
            }
            scareCalm.put(m, 0.0);
            double d = Math.hypot(m.getX() - player.getX(), m.getY() - player.getY());
            if (d <= SCARE_RANGE && !scared.contains(m)) {
                scared.add(m);
                scare.trigger();
            }
        }
    }

    private void resumeGame() {
        state = resumeState;
        resumeState = State.PLAYING;
        keys.clearPressed();
    }

    private void doPauseAction(PauseMenu.Action a) {
        switch (a) {
            case RESUME: resumeGame(); break;
            case UNSTUCK: unstuck(); resumeGame(); break;
            case SELECT_CHARACTER: state = State.INACTIVE; keys.clearPressed(); onSelectCharacter.run(); break;
            case MENU: leaveToMenu(); break;
            case STORYLINE: roll.start(false); break;
            default: break;
        }
    }

    /** Unstuck / Reset: if the player is inside something solid, pop out to the nearest free tile; otherwise go back to the floor's start. */
    private void unstuck() {
        GameMap map = maps.current();
        CollisionMap col = map.getCollision();
        Rectangle2D hb = player.getHitbox();
        boolean stuck = !col.isBoxFree(hb.getX(), hb.getY(), hb.getWidth(), hb.getHeight());
        Point p = stuck ? col.nearestFree((int) (player.getX() / GameMap.TILE), (int) (player.getY() / GameMap.TILE)) : map.getArrival();
        player.setPosition(p.x * GameMap.TILE + GameMap.TILE / 2.0, p.y * GameMap.TILE + GameMap.TILE - 6);
        if (searchTarget != null) { searchTarget.cancel(); searchTarget = null; } autoSearch = false;
        snapCamera();
        ui.toast(stuck ? "Back on solid ground." : "Back at the start of this floor.");
    }

    private void leaveToMenu() {
        state = State.INACTIVE;
        keys.clearPressed();
        onExitToMenu.run();
    }

    private void updatePlaying(double dt) {
        if (lib != null && maps.getCurrentId() == MapRegistry.LIBRARY && lib.modal()) {     // a page, the notebook or the vault keypad is open
            for (int kc : LibraryPuzzle.MODAL_KEYS) if (keys.consume(kc)) lib.key(kc, libHost);
            lib.update(dt, player.getX(), player.getY());
            return;
        }
        boolean fKey = keys.consume(KeyEvent.VK_F), hKey = keys.consume(KeyEvent.VK_H), dbgKey = keys.consume(KeyEvent.VK_BACK_QUOTE), qKey = keys.consume(KeyEvent.VK_Q);
        boolean lKey = keys.consume(KeyEvent.VK_L);
        boolean kKey = keys.consume(KeyEvent.VK_K), jKey = keys.consume(KeyEvent.VK_J);
        boolean uKey = keys.consume(KeyEvent.VK_U);                          // debug: ` then U = unlock the pause menu's Storyline
        boolean iKey = keys.consume(KeyEvent.VK_I);                          // debug: H, then I = Autophobia jumpscare now
        boolean eKey = keys.consume(KeyEvent.VK_E), esc = keys.consume(KeyEvent.VK_ESCAPE);
        boolean spc = keys.consume(KeyEvent.VK_SPACE);
        boolean skip = keys.consume(KeyEvent.VK_ENTER) | (spc && dialogue.isActive());
        boolean hopKey = spc && !dialogue.isActive();                         // SPACE hops in the hospital
        boolean k1 = keys.consume(KeyEvent.VK_1), k2 = keys.consume(KeyEvent.VK_2), k3 = keys.consume(KeyEvent.VK_3), k4 = keys.consume(KeyEvent.VK_4);
        boolean gKey = keys.consume(KeyEvent.VK_G);                 // set a music box / radio down
        if (keys.consume(KeyEvent.VK_M)) mapOn = !mapOn;
        boolean bKey = keys.consume(KeyEvent.VK_B);                 // notebook (library)
        boolean nKey = keys.consume(KeyEvent.VK_N);                 // debug (H, then N): start the chase right away

        wake.update(dt);
        if (!wake.active() && !dialogue.isActive() && graceT > 0) graceT -= dt;
        if (keyPopupT > 0) keyPopupT -= dt;
        if (huntTimer > 0) {
            huntTimer -= dt;
            if (huntTimer <= 0) for (Monster m : maps.current().getMonsters()) if (m instanceof Monster.Crawler) ((Monster.Crawler) m).setHunt(false);
        }
        if (wakeTalk && !wake.active()) {                    // after the intro: confused, finds the flashlight, must explore
            wakeTalk = false;
            dialogue.say("...Where am I?", "My head... I can't remember how I got here.",
                    "There's something in my hand. A flashlight.", "It's so dark in here. I have to find out where this is.",
                    "(Aim with the mouse. F = flashlight.  W A S D = move, SHIFT = run, C = crouch, E = interact, Q = inventory, M = map.)",
                    "(Press ESC at any time to pause and read the control guide and field manual.)");
        }
        int chNow = maps.getCurrentId();                      // the manual's chapters open as the maps are reached
        if (chNow >= 1 && chNow <= 4 && chNow > chapterReached) {
            if (chapterReached > 0) ui.toast("CHAPTER " + chNow + " UNLOCKED - press ESC, then Controls, to read its guide and quest.");
            chapterReached = chNow;
        }
        pauseMenu.setChapter(chapterReached, chNow);
        if (hKey) lighting.setEnabled(true);                 // H = the dark comes back (hard mode)
        if (lKey) lighting.setEnabled(false);                // L = lights on, the dark is switched off
        if (dbgKey) debug = !debug;                          // debug moved to the ` key (top left, under ESC)
        if (skip) dialogue.skip();
        if (esc) { if (inv.isOpen()) inv.close(); else state = State.PAUSED; return; }
        if (transition.isBusy()) return;

        if (fKey) {
            if (batteriesCarried > 0 && StoryItems.flashlightDead(player)) useSpareBattery();   // dead flashlight + a spare battery: swap it in
            else player.toggleFlashlight();
        }
        if (qKey) inv.toggle();
        if (debug && k1) goToMap(MapRegistry.FLOOR_1, null);        // floor jumps only in debug mode (`): they skip the quest
        if (debug && k2) goToMap(MapRegistry.FLOOR_2, null);
        if (debug && k3) goToMap(MapRegistry.LIBRARY, null);
        if (debug && k4) goToMap(MapRegistry.HOSPITAL, null);
        if (bKey && lib != null && maps.getCurrentId() == MapRegistry.LIBRARY) lib.openNotebook();

        GameMap map = maps.current();
        CollisionMap col = map.getCollision();

        double dx = (keys.right() ? 1 : 0) - (keys.left() ? 1 : 0);
        double dy = (keys.down() ? 1 : 0) - (keys.up() ? 1 : 0);
        int floor = maps.getCurrentId();
        List<Cabinet> cabs = cabinets.getOrDefault(floor, Collections.<Cabinet>emptyList());
        List<IronDoor> irons = ironDoors.getOrDefault(floor, Collections.<IronDoor>emptyList());
        if (debug && iKey && player.isAlive() && !autophobia.active()) autophobia.spawn(player.getX(), player.getY());
        if (debug && uKey) { StorylineRoll.markUnlocked(); pauseMenu.setStorylineUnlocked(true); ui.toast("Storyline unlocked (debug)."); }
        if (debug && kKey) debugPlaceCabinet(floor);
        if (debug && jKey) debugPlaceIronDoor(floor);

        PlankBridge pb = planks.get(floor);
        if (pb != null) {
            if (pb.update(player, col, planksCarried)) ui.toast("Another plank turns up in the debris nearby.");
            if (pb.onlyLastGapLeft()) {                              // only the leap is left: the planks are useless now
                saveCheckpoint(3);                                   // if the leap is failed, CONTINUE puts you back at the edge
                if (planksCarried > 0) { planksCarried = 0; ui.toast("The last gap is too wide for planks. You drop the rest."); }
                pb.removeLoosePlanks();
            }
            if (pb.allCrossed()) quest.setFlag("bridges_done");      // every gap is bridged: the way to the hatch is open
        }
        StoryItems si = story.get(floor);
        if (si != null) si.update(player);
        boolean itemSpot = si != null && si.hasTarget();
        if (lib != null && floor == MapRegistry.LIBRARY) lib.update(dt, player.getX(), player.getY());
        boolean libSpot = lib != null && floor == MapRegistry.LIBRARY && lib.hasTarget();
        double bat = player.getBattery();                            // battery warnings
        if (bat > 30) batteryLowWarned = false;
        if (player.isFlashlightOn() && bat < 12 && !batteryLowWarned) {
            batteryLowWarned = true;
            ui.toast(batteriesCarried > 0 ? "Battery low. When it dies, press F to swap in a spare." : "Battery low. It does not recharge: find a spare battery.");
        }
        boolean dead = StoryItems.flashlightDead(player) && bat <= 0.5;
        if (!dead) batteryDeadWarned = false;
        else if (!batteryDeadWarned) {
            batteryDeadWarned = true;
            ui.toast(batteriesCarried > 0 ? "The flashlight died. Press F to swap in a battery (" + batteriesCarried + ")." : "The flashlight died. Find a battery (Q opens your inventory).");
        }
        boolean plankSpot = pb != null && pb.hasTarget(player, col);
        nearCabinet = player.isAlive() && !interactBlocked(map, irons) && !plankSpot && !itemSpot && !libSpot
                ? Cabinet.nearestUnsearched(cabs, player.getHitbox(), SEARCH_REACH) : null;
        hideSpot = nearCabinet == null && player.isAlive() && !hosp.active() && !interactBlocked(map, irons) && !plankSpot && !itemSpot && !libSpot
                && !dec.hidden() ? dec.hideSpot(cabs, player.getHitbox(), SEARCH_REACH) : null;
        boolean anyHunt = false;
        for (Monster m : map.getMonsters()) if (m instanceof Monster.Crawler && ((Monster.Crawler) m).isHunting()) anyHunt = true;
        if (dec.hidden()) {                                          // E or a move key brings you out
            if (eKey || keys.up() || keys.down() || keys.left() || keys.right() || !player.isAlive()) dec.unhide();
            eKey = false;
        } else if (hideSpot != null && eKey && !anyHunt) { dec.hide(hideSpot, player); eKey = false; }
        // one press of E starts the search and it carries on by itself. Moving away cancels it, E does nothing while it runs, and a short pause follows.
        if (searchCool > 0) searchCool -= dt;
        boolean moveHeld = keys.up() || keys.down() || keys.left() || keys.right();
        if (autoSearch) {
            searchAge += dt;
            if (nearCabinet == null || dec.hidden() || !player.isAlive() || (moveHeld && searchAge > 0.3)) { autoSearch = false; searchCool = 0.8; }
        } else if (eKey && nearCabinet != null && !dec.hidden() && searchCool <= 0 && player.isAlive()) { autoSearch = true; searchAge = 0; eKey = false; }
        boolean searching = autoSearch && nearCabinet != null && !dec.hidden();
        if (searching) {
            if (searchTarget != nearCabinet) {
                if (searchTarget != null) searchTarget.cancel();
                searchTarget = nearCabinet;
                onSearchStart(nearCabinet);                      // the hold just began on this cabinet
            }
            boolean rushing = keys.run();
            dec.searchTick(dt, rushing, player.getX(), player.getY());
            if (nearCabinet.advance(dt * dec.searchSpeed(rushing))) { finishSearch(floor, cabs, nearCabinet); searching = false; autoSearch = false; searchCool = 0.8; }
        } else if (searchTarget != null) {
            searchTarget.cancel();
            searchTarget = null;
            dec.searchStop();
        }
        boolean hospOn = floor == MapRegistry.HOSPITAL && hosp.active();
        if (hospOn) hosp.setHeld(keys.interact() && player.isAlive());
        if (hospOn && hosp.update(dt, player, hopKey, eKey && player.isAlive())) eKey = false;     // E toppled a cabinet
        player.setFrozen(searching || wake.active() || dec.hidden() || (hospOn && hosp.freeze()));

        player.setInput(dx, dy, keys.run(), keys.crouch());
        double batBefore = player.getBattery();
        player.update(dt, col);
        if (!player.isFlashlightOn() && player.getBattery() > batBefore) StoryItems.setBattery(player, batBefore);   // no free recharging: only a new battery refills it
        boolean anyHunting = false;
        for (Monster m : map.getMonsters()) if (m.isAlive() && m.getThreat() > 0.3) anyHunting = true;
        autophobia.update(dt, player.getX(), player.getY(), player.isFlashlightOn(), keys.run(), !anyHunting && !dialogue.isActive(),
                player.isAlive() && !hosp.active() && chase == null && leap == null && !scare.shaking() && !anyHunting && !(lib != null && lib.lapActive()));

        autophobia.observe(dt, aimAngle, dx, dy, player.isAlive() && !hosp.active() && chase == null && leap == null && !anyHunting);
        Autophobia.Variant fx = autophobia.pollEffect();
        if (fx != null) applyAutophobiaEffect(fx);
        updateHaunt(dt, map);

        for (Noise n : player.drainNoises()) {
            noises.add(n);
            if (dec.hidden() || dec.inSafeRoom()) continue;           // hiding or inside a safe room: your footsteps do not carry
            for (Monster m : map.getMonsters()) if (m.isAlive() && n.reaches(m.getX(), m.getY())) m.hear(n);
        }
        noises.removeIf(n -> { n.update(dt); return n.isExpired(); });

        updateFlashlightAim(col);                       // the beam follows the mouse / trackpad ONLY (WASD never turns it)

        boolean decOn = floor != MapRegistry.HOSPITAL && !hosp.active();
        if (decOn) {
            dec.buildRooms(floor, map, irons);
            dec.update(dt, floor, map, player);
            dec.seal(floor, map, player.getX(), player.getY());
            atmo.update(dt, floor, map, player, threat, wake.active());
        } else atmo.restoreMusic();
        boolean safe = decOn && (dec.hidden() || dec.inSafeRoom());
        double noiseR = safe ? 0 : player.getNoiseRadius();
        boolean beamOn = player.isFlashlightOn() && player.isAlive() && !safe;
        for (Monster m : map.getMonsters()) {
            if (graceT > 0 && floor != MapRegistry.HOSPITAL) continue;               // asleep for the first minute
            m.setTargetConcealed(safe);
            m.setTargetNoise(noiseR);
            m.setPlayerLightOn(beamOn);
            m.setLit(beamOn && beamHits(m, col));
            m.update(dt, col);
        }
        if (decOn) dec.unseal(map);
        map.updateDoors(dt);
        for (IronDoor d : irons) d.update(dt);

        double target = 0;
        for (Monster m : map.getMonsters()) {
            if (!m.isAlive()) continue;
            double d = Math.hypot(m.getX() - player.getX(), m.getY() - player.getY());
            target = Math.max(target, m.getThreat() * Math.max(0, 1 - d / 520.0));
        }
        threat += (target - threat) * Math.min(1, dt * 3);

        if (debug && nKey && maps.getCurrentId() == MapRegistry.FLOOR_1 && !chaseDone) { chaseArmed = true; chaseDelay = 0; }
        if (CHASE_ENABLED && !chaseDone && !chaseArmed && chase == null && floor == MapRegistry.FLOOR_1 && player.isAlive() && !irons.isEmpty()) {
            IronDoor stairsGate = irons.get(irons.size() - 1);       // carrying the silver key and walking up to the stairs gate: it comes
            silverHeldT = stairsGate.isLocked() && hasKeyFor(stairsGate) ? silverHeldT + dt : 0;
            if (silverHeldT > 25) {                                  // safety net: holding the silver key this long always brings the Phantasm
                silverHeldT = 0;
                armChase("silver key held for 25 s", 0.5);
                dialogue.clear();
                dialogue.say("...The humming stopped.", "Something is breathing right behind me.");
            } else if (stairsGate.isLocked() && hasKeyFor(stairsGate)
                    && Math.hypot(stairsGate.bounds.getCenterX() - player.getX(), stairsGate.bounds.getCenterY() - player.getY()) < 4.5 * GameMap.TILE) {
                armChase("silver key carried to the stairs gate", 0.8);
                dialogue.clear();
                dialogue.say("...The humming stopped.", "Something is breathing right behind me.");
            }
        }
        if (chaseArmed && maps.getCurrentId() == MapRegistry.FLOOR_1 && player.isAlive()) {
            chaseDelay -= dt;
            if (chaseDelay <= 0) {
                chaseArmed = false;
                if (beginChase(map)) return;                   // the chase takes over from the next frame
            }
        }

        String gk = gateKey(map);
        boolean gateSp = gateSpeaks;
        boolean wasTalking = dialogue.isActive();
        if (eKey && gk != null && !gate.ready(gk, gateSp)) eKey = false;       // locked: ignore the press (no repeated sound / text)
        gateAudio = 0;
        boolean eUsed = eKey;
        Portal portal = map.portalAt(player.getHitbox());
        boolean stairsOpen = portal != null && !stairsLocked(portal);
        if (portal != null && eKey && player.isAlive() && stairsOpen
                && CHASE_ENABLED && !chaseDone && chase == null && maps.getCurrentId() == MapRegistry.FLOOR_1 && portal.getTargetMapId() == MapRegistry.FLOOR_2) {
            armChase("stairs used before the chase", 0.3);           // whatever opened the gate: the Phantasm always comes first
            dialogue.clear();
            dialogue.say("The stairs... wait. Something is behind me.");
        }
        else if (portal != null && eKey && player.isAlive() && stairsOpen)
            transition.start(() -> goToMap(portal.getTargetMapId(), portal.getArriveTile()));
        else if (eKey && player.isAlive()) {
            IronDoor iron = nearestIronDoor(irons);            // standing at the locked stairs: the gate in front of them comes first
            int crossedBefore = pb != null ? pb.crossedCount() : 0;
            StoryItems.Use su = iron == null && si != null ? si.interact() : null;      // a music box, radio, satchel, tape or battery in reach comes first
            boolean lu = iron == null && su == null && libSpot && lib.interact(libHost);     // a book, the diary or the vault
            PlankBridge.Result pr = iron == null && su == null && !lu && pb != null ? pb.interact(player, col, planksCarried) : PlankBridge.Result.NONE;
            if (iron != null) useIronDoor(iron);
            else if (su != null) useStoryItem(su);
            else if (lu) { /* handled by the library puzzle */ }
            else if (pr == PlankBridge.Result.PICKED_UP) { planksCarried++; ui.toast("Picked up a wooden plank (" + planksCarried + ")."); }
            else if (pr == PlankBridge.Result.PLACED) {
                planksCarried--;
                ui.toast(pb.crossedCount() > crossedBefore ? "Gap bridged (" + pb.crossedCount() + "/" + pb.holeCount() + ")." : "You lay the plank across the gap.");
                Noise nz = new Noise(player.getX(), player.getY(), 4.5 * GameMap.TILE);   // hammering boards is loud
                noises.add(nz);
                for (Monster m : map.getMonsters()) if (m.isAlive() && nz.reaches(m.getX(), m.getY())) m.hear(nz);
            }
            else if (pr == PlankBridge.Result.LEAP) beginLeap(pb);
            else if (pr == PlankBridge.Result.HOP) beginHop(pb);
            else if (pr == PlankBridge.Result.NO_PLANK) ui.toast("You need a wooden plank to cross this.");
            else if (portal != null) ui.toast(isHatch(portal) ? "The hatch won't budge. There's a tape on this floor... I have to find it first." : "Locked. Requires the " + stairsKeyName() + " Key.");
            else if (map.interactDoor(player.getHitbox(), DOOR_REACH)) Sound.play(rng.nextBoolean() ? "door_open_1" : "door_open_2", 0.8);
        }

        if (eUsed && gk != null) {
            if (gk.startsWith("door:")) gateAudio = Math.max(gateAudio, InteractionGate.seconds("door_open_1", 0.6));
            else if (gk.startsWith("lib:")) gateAudio = Math.max(gateAudio, 0.8);
            gate.used(gk, gateAudio, dialogue.isActive() && !wasTalking);
        }
        quest.update(player, maps.getCurrentId());
        autosave();
        updateCamera(map);
        updateFlashlightAim(col);                       // re-aim with the final camera position of this frame

        if (!player.isAlive()) {
            gameOverDelay += dt;
            if (maps.getCurrentId() == MapRegistry.LIBRARY && lib != null && lib.lapActive()) libScare.start();      // caught before the exit opened
            libScare.update(dt);
            if (player.isDeathAnimationDone() && gameOverDelay > 2.0 && !libScare.active()) { state = State.GAME_OVER; keys.clearPressed(); }
        } else if (quest.isFinished() && !dialogue.isActive()) {
            startEnding();
        } else if (maps.getCurrentId() == MapRegistry.HOSPITAL && hosp.done()) {      // safety net: the ending has played, so the story rolls even if a line is stuck
            endT += dt;
            if (endT > 12) { System.out.println("[Ending] forcing the storyline roll"); dialogue.clear(); startEnding(); }
        }
    }

    private double endT;

    /** The game is over: the pause menu's Storyline button opens for good and the story rolls, like the end of a movie. */
    private void startEnding() {
        System.out.println("[Ending] storyline starts");
        state = State.ESCAPED;
        keys.clearPressed();
        StorylineRoll.markUnlocked();
        pauseMenu.setStorylineUnlocked(true);
        roll.start(true);
    }

    /**
     * Flashlight aim. ONLY the mouse / trackpad controls it - pressing W, A, S or D never turns the beam.
     * The angle is measured from the player's chest (as it appears on screen) to the cursor, with no easing, so the
     * beam stays locked to the cursor even while you walk and the camera scrolls. Until the mouse has moved for the
     * first time, the beam keeps its starting angle. The lens sits 20px in front of the chest, toward the cursor.
     */
    private void updateFlashlightAim(CollisionMap col) {
        double chestX = player.getX(), chestY = player.getY() - 20;
        if (MOUSE_AIM_ENABLED && mouseSeen)
            aimAngle = Math.atan2(mouseY - (chestY - camY) * ZOOM, mouseX - (chestX - camX) * ZOOM);
        lightX = chestX + Math.cos(aimAngle) * 20;
        lightY = chestY + Math.sin(aimAngle) * 20;
        for (int i = 0; i < 4 && col.isSolidPixel(lightX, lightY); i++) {      // lens would be inside a wall: pull it back
            lightX = chestX + (lightX - chestX) * 0.5;
            lightY = chestY + (lightY - chestY) * 0.5;
        }
    }

    // ============================================================ ending of floor 1: the key-combo chase
    /**
     * Starts the chase that ends floor 1. The route is found with the same path finder the monsters use: from where you
     * stand to the foot of the silver gate (the stairs up). The Phantasm starts a few tiles behind you.
     * Returns false (and changes nothing) if there is no usable route.
     */
    private void armChase(String why, double delay) {
        if (chaseArmed) return;
        chaseArmed = true;
        chaseDelay = delay;
        System.out.println("[Chase] armed: " + why);
    }

    private boolean beginChase(GameMap map) {
        CollisionMap col = map.getCollision();
        List<IronDoor> irons = ironDoors.getOrDefault(MapRegistry.FLOOR_1, Collections.<IronDoor>emptyList());
        Monster.Crawler crawler = null;
        for (Monster m : map.getMonsters()) if (m instanceof Monster.Crawler) { crawler = (Monster.Crawler) m; break; }
        if (irons.isEmpty() || crawler == null) {
            System.err.println("[Chase] floor 1 has no iron gate or no crawler: chase skipped (gates=" + irons.size() + ", crawler=" + (crawler != null) + ")");
            ui.toast("[Chase skipped: no crawler / gate on floor 1 - see console]");
            chaseDone = true;
            return false;
        }
        IronDoor gate = irons.get(irons.size() - 1);
        int t = GameMap.TILE;
        List<Point> route = new ArrayList<>();
        int startIdx = 0;
        col.setDoorsSolid(false);                                    // every door counts as passable for the route
        try {
            Point goal = col.nearestFree((int) (gate.bounds.getCenterX() / t), (gate.bounds.y + gate.bounds.height) / t);
            Point me = col.nearestFree((int) (player.getX() / GameMap.TILE), (int) (player.getY() / GameMap.TILE));
            List<Point> main = col.findPath(me.x, me.y, goal.x, goal.y, true);
            if (main.size() < 6) {                                   // standing right at the gate: run on through it, to the foot of the stairs
                Portal upP = upStairs(map);
                if (upP != null) {
                    Rectangle z = upP.getZone();
                    Point g2 = col.nearestFree(z.x + z.width / 2, z.y + z.height / 2);
                    List<Point> alt = col.findPath(me.x, me.y, g2.x, g2.y, true);
                    if (alt.size() > main.size()) { main = alt; goal = g2; }
                }
            }
            if (main.size() < 3) {                                   // really no room for a chase: never keep the stairs shut because of it
                System.err.println("[Chase] only " + main.size() + " tiles to the stairs: chase skipped");
                ui.toast("[Chase skipped: no route to the stairs - see console]");
                chaseDone = true;
                return false;
            }

            // [LESSON: DSA | 2D array]
            // dMe stores indexed int data in nested arrays.
            int[][] dMe = col.distanceField(me.x, me.y), dGoal = col.distanceField(goal.x, goal.y);
            Point tail = null;
            int bestScore = Integer.MIN_VALUE;
            for (int r = 0; r < col.getRows(); r++)
                for (int c = 0; c < col.getCols(); c++) {
                    int a = dMe[r][c], b = dGoal[r][c];
                    if (a < 3 || a > 9 || b <= dGoal[me.y][me.x] || col.getDoorAt(c, r) != null) continue;   // behind you, not in a doorway
                    int score = -Math.abs(a - 6);                    // about 6 tiles back
                    if (score > bestScore) { bestScore = score; tail = new Point(c, r); }
                }
            if (tail != null) {
                List<Point> back = col.findPath(tail.x, tail.y, me.x, me.y, true);
                if (back.size() > 1) { route.addAll(back); startIdx = back.size() - 1; }
            }
            if (route.isEmpty()) route.add(me);
            route.addAll(main.subList(1, main.size()));
        } finally {
            col.setDoorsSolid(true);
        }
        searchTarget = null;
        nearCabinet = null;
        player.setFrozen(false);
        System.out.println("[Chase] started: route " + route.size() + " tiles, player at index " + startIdx);
        chase = new ChaseScene(player, crawler, route, startIdx, System.nanoTime());
        chaseDone = true;
        dialogue.clear();
        dialogue.say("It's here! Don't stop - GO!");
        Sound.play("scream", 1.0);
        keys.clearPressed();
        state = State.CHASE;
        return true;
    }

    private void updateChase(double dt) {
        if (chase == null) { state = State.PLAYING; return; }
        if (keys.consume(KeyEvent.VK_ESCAPE)) { resumeState = State.CHASE; state = State.PAUSED; return; }
        if (keys.consume(KeyEvent.VK_ENTER) | keys.consume(KeyEvent.VK_SPACE)) dialogue.skip();
        if (!player.isAlive()) {                                     // clawed to death: the normal death sequence takes over
            chase.end();
            chase = null;
            state = State.PLAYING;
            return;
        }
        if (transition.isBusy()) return;                             // fading out to the next floor: the world waits
        GameMap map = maps.current();
        CollisionMap col = map.getCollision();
        chase.update(dt, keys, col);
        noises.clear();
        threat += (1 - threat) * Math.min(1, dt * 3);                // full red vignette while it hunts you
        map.updateDoors(dt);
        for (IronDoor d : ironDoors.getOrDefault(maps.getCurrentId(), Collections.<IronDoor>emptyList())) d.update(dt);
        updateCamera(map);
        updateFlashlightAim(col);
        if (!player.isAlive()) return;                               // died this frame: handled above next frame
        if (chase.isComplete()) finishChase(map);
    }

    /** Last combo solved: the silver key opens the gate, then fade out and arrive on floor 2. */
    private void finishChase(GameMap map) {
        List<IronDoor> irons = ironDoors.getOrDefault(MapRegistry.FLOOR_1, Collections.<IronDoor>emptyList());
        if (!irons.isEmpty() && irons.get(irons.size() - 1).isLocked()) useIronDoor(irons.get(irons.size() - 1));
        Portal up = upStairs(map);
        dialogue.clear();
        dialogue.say("Through the gate... up the stairs. Don't look back.");
        transition.start(() -> {
            if (chase != null) chase.end();
            chase = null;
            state = State.PLAYING;
            keys.clearPressed();
            if (up != null) goToMap(up.getTargetMapId(), up.getArriveTile());
        });
    }

    // ============================================================ floor 2: the leap of faith (the last gap is one plank short)
    private List<Point> leapRoute;

    /**
     * The Phantasm that is ALWAYS after you while you jump: the nearest crawler is put on the floor about 10 tiles behind the
     * player (on the player's side of the gap) and walks the route to the player's tile. leapRoute = that route (null = none).
     */
    private Monster.Crawler leapMonster(GameMap map) {
        leapRoute = null;
        Monster.Crawler best = null;
        double bd = Double.MAX_VALUE;
        for (Monster m : map.getMonsters()) {
            if (!(m instanceof Monster.Crawler) || !m.isAlive()) continue;
            double d = Math.hypot(m.getX() - player.getX(), m.getY() - player.getY());
            if (d < bd) { bd = d; best = (Monster.Crawler) m; }
        }
        if (best == null) { System.err.println("[Leap] no crawler on this floor: no Phantasm"); return null; }
        CollisionMap col = map.getCollision();
        col.setDoorsSolid(false);
        try {
            Point me = col.nearestFree((int) (player.getX() / GameMap.TILE), (int) (player.getY() / GameMap.TILE));
            int[][] dist = col.distanceField(me.x, me.y);
            Point tail = null;
            int bestScore = Integer.MIN_VALUE;
            for (int r = 0; r < col.getRows(); r++)
                for (int c = 0; c < col.getCols(); c++) {
                    int a = dist[r][c];
                    if (a < 3 || a > 12 || col.getDoorAt(c, r) != null) continue;
                    int score = -Math.abs(a - 6);                // about 6 tiles back: close enough to be on screen
                    if (score > bestScore) { bestScore = score; tail = new Point(c, r); }
                }
            if (tail == null) { System.err.println("[Leap] no tile 3-12 steps from the player: the Phantasm cannot be placed"); return null; }
            List<Point> route = col.findPath(tail.x, tail.y, me.x, me.y, true);
            if (route.size() < 4) { System.err.println("[Leap] route to the player too short: no Phantasm"); return null; }
            leapRoute = route;
        } finally {
            col.setDoorsSolid(true);
        }
        return best;
    }

    /** After the leap of faith: jump over the last gap again, in either direction, at once. */
    private void beginHop(PlankBridge pb) {
        Point land = pb.leapLanding();
        if (land == null) return;
        leap = LeapScene.hop(player, land);
        leapIntro = false;
        leapTriesSeen = 0;
        keys.clearPressed();
        state = State.LEAP;
    }

    private void beginLeap(PlankBridge pb) {
        Point land = pb.leapLanding();
        if (land == null) return;
        Monster.Crawler hunter = leapMonster(maps.current());
        leap = new LeapScene(player, land, hunter, leapRoute, System.nanoTime());
        Sound.play("scream", 1.0);
        dialogue.clear();
        dialogue.say(LEAP_INTRO);
        leapTriesSeen = 0;
        leapHalf = 0;
        leapIntro = true;
        keys.clearPressed();
        state = State.LEAP;
    }

    private void updateLeap(double dt) {
        if (leap == null) { state = State.PLAYING; return; }
        if (keys.consume(KeyEvent.VK_ESCAPE)) {                      // step back from the edge, try again whenever you like
            leap.end();
            leap = null;
            state = State.PLAYING;
            keys.clearPressed();
            ui.toast("You step back from the edge.");
            return;
        }
        if (!player.isAlive()) {                                     // clawed to death: the normal death sequence takes over
            leap.end();
            leap = null;
            state = State.PLAYING;
            return;
        }
        if (keys.consume(KeyEvent.VK_ENTER) | keys.consume(KeyEvent.VK_SPACE)) dialogue.skip();
        GameMap map = maps.current();
        boolean hopping = leap.isHop();
        if (!dialogue.isActive()) leapIntro = false;
        leap.update(dt, keys, map.getCollision(), leapIntro);
        if (hopping) {
            // an instant hop: no lines of fear
        } else if (leap.tries() > leapTriesSeen) {                    // froze or slipped: a line of fear
            dialogue.clear();
            dialogue.say(LEAP_FAIL[(leap.tries() - 1) % LEAP_FAIL.length]);
            leapTriesSeen = leap.tries();
            leapHalf = 0;
        } else if (leapHalf == 0 && leap.progress() >= leap.length() / 2) {
            leapHalf = 1;
            dialogue.clear();
            dialogue.say("Almost there... keep going!");
        }
        map.updateDoors(dt);
        updateCamera(map);
        updateFlashlightAim(map.getCollision());
        if (leap.isComplete()) {
            PlankBridge pb = planks.get(maps.getCurrentId());
            if (pb != null) pb.completeLeap();
            leap.end();
            leap = null;
            state = State.PLAYING;
            keys.clearPressed();
            if (!hopping) {
                dialogue.clear();
                dialogue.say(LEAP_WIN);
            }
        }
    }

    private void snapCamera() {
        updateCamera(maps.current());
    }

    private void updateCamera(GameMap map) {
        double vw = SCREEN_W / ZOOM, vh = SCREEN_H / ZOOM;
        camX = Math.max(0, Math.min(map.getPixelWidth() - vw, player.getX() - vw / 2));
        camY = Math.max(0, Math.min(map.getPixelHeight() - vh, player.getY() - 30 - vh / 2));
    }

    @Override protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        Graphics2D g2 = (Graphics2D) g;
        int w = getWidth(), h = getHeight();
        long nowNs = System.nanoTime();
        if (lastPaintNs != 0) atmo.perf((nowNs - lastPaintNs) / 1e6);          // slow frames switch the optional effects off
        lastPaintNs = nowNs;
        double sc = Math.min(w / (double) SCREEN_W, h / (double) SCREEN_H);          // fit, never stretch
        viewScale = sc;
        viewOffX = (w - SCREEN_W * sc) / 2.0;
        viewOffY = (h - SCREEN_H * sc) / 2.0;
        g2.setColor(Color.BLACK);
        g2.fillRect(0, 0, w, h);
        if (Math.abs(sc - 1.0) < 0.01) {                                              // window is exactly the game size: draw straight to the screen
            g2.translate(viewOffX, viewOffY);
            g2.clipRect(0, 0, SCREEN_W, SCREEN_H);
            render(g2);
            return;
        }
        // A bigger window: draw the whole frame once at 1000x650 (fast, pixel-exact), then enlarge that single picture.
        if (frameBuf == null) frameBuf = new BufferedImage(SCREEN_W, SCREEN_H, BufferedImage.TYPE_INT_RGB);
        Graphics2D fg = frameBuf.createGraphics();
        fg.setClip(0, 0, SCREEN_W, SCREEN_H);
        render(fg);
        fg.dispose();
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g2.drawImage(frameBuf, (int) Math.round(viewOffX), (int) Math.round(viewOffY), (int) Math.round(SCREEN_W * sc), (int) Math.round(SCREEN_H * sc), null);
    }

    public void render(Graphics2D g2) {
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        State s = state;
        if (s == State.INACTIVE || maps == null) { g2.setColor(Color.BLACK); g2.fillRect(0, 0, SCREEN_W, SCREEN_H); return; }
        boolean leapShake = leap != null && leap.shake() > 0.01;
        boolean hospShake = hosp.shaking() && maps.getCurrentId() == MapRegistry.HOSPITAL;
        boolean scareShake = (scare.shaking() || autophobia.shaking() || hospShake) && s != State.PAUSED;
        boolean lowShake = s == State.PLAYING && maps.getCurrentId() != MapRegistry.HOSPITAL && atmo.shakeAmount() > 0.05;     // badly hurt: the picture trembles
        if (scareShake || leapShake || lowShake || (chase != null && chase.shake() > 0.01)) {    // screen shake when it claws you / the ghost face
            AffineTransform keep = g2.getTransform();
            if (scareShake) g2.translate(scare.shakeX() + autophobia.shakeX() + (hospShake ? hosp.shakeX() : 0), scare.shakeY() + autophobia.shakeY() + (hospShake ? hosp.shakeY() : 0));
            else if (leapShake) g2.translate(leap.shakeX(), leap.shakeY());
            else if (chase != null && chase.shake() > 0.01) g2.translate(chase.shakeX(), chase.shakeY());
            else g2.translate(atmo.shakeX(), atmo.shakeY());
            renderWorld(g2);
            g2.setTransform(keep);
        } else {
            renderWorld(g2);
        }
        if (maps.getCurrentId() == MapRegistry.HOSPITAL) hosp.drawOverlay(g2, SCREEN_W, SCREEN_H);   // golden / decayed tint, timer
        boolean endWhite = maps.getCurrentId() == MapRegistry.HOSPITAL && hosp.whiteScreen();       // the ending: only white, the beeping and the words
        if (endWhite) {
            g2.setColor(new Color(255, 252, 240));
            g2.fillRect(0, 0, SCREEN_W, SCREEN_H);
        } else {
            scare.draw(g2, SCREEN_W, SCREEN_H);                          // the ghost face (see-through, over the world, under the HUD)
            drawHud(g2, chase != null || leap != null ? null : interactPrompt(maps.current()));
            ui.draw(g2, keys, player, SCREEN_W, SCREEN_H);
            if (inv.isOpen()) { fillInventory(); inv.draw(g2, SCREEN_W, SCREEN_H, mouseX, mouseY); }
            drawKeys(g2);
            if (maps.getCurrentId() != MapRegistry.HOSPITAL) dec.drawHud(g2, normalFont, SCREEN_W, SCREEN_H);
        }
        dialogue.draw(g2, SCREEN_W, SCREEN_H - 90);
        if (lib != null && maps.getCurrentId() == MapRegistry.LIBRARY) lib.drawOverlay(g2, SCREEN_W, SCREEN_H);     // pages, notebook, vault keypad
        wake.draw(g2, SCREEN_W, SCREEN_H);
        libScare.draw(g2, SCREEN_W, SCREEN_H);
        autophobia.drawOverlay(g2, SCREEN_W, SCREEN_H);                  // the Phantasm lunges across the WHOLE screen (over the HUD), about a second
        if (chase != null) chase.draw(g2, SCREEN_W, SCREEN_H);
        if (leap != null) leap.draw(g2, SCREEN_W, SCREEN_H);
        transition.draw(g2, SCREEN_W, SCREEN_H);
        if (s == State.PAUSED) pauseMenu.draw(g2, SCREEN_W, SCREEN_H);
        if (s == State.GAME_OVER) drawCenterMessage(g2, "YOU DIED", "Press ENTER to return to the title", new Color(0, 0, 0, 205), new Color(160, 30, 24));
        if (s == State.ESCAPED) drawCenterMessage(g2, "YOU ESCAPED", "Press ENTER to return to the title", new Color(0, 0, 0, 205), new Color(200, 190, 150));
        roll.draw(g2, SCREEN_W, SCREEN_H);                                // on top of everything
    }

    private void renderWorld(Graphics2D g2) {
        g2.setColor(Color.BLACK);
        g2.fillRect(0, 0, SCREEN_W, SCREEN_H);
        GameMap map = maps.current();
        int cx = (int) camX, cy = (int) camY;
        int viewW = (int) (SCREEN_W / ZOOM) + GameMap.TILE, viewH = (int) (SCREEN_H / ZOOM) + GameMap.TILE;

        AffineTransform base = g2.getTransform();
        g2.scale(ZOOM, ZOOM);
        g2.translate(-cx, -cy);
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);

        map.render(g2, cx, cy, viewW, viewH);
        atmo.drawDecals(g2, maps.getCurrentId(), map, cx, cy, viewW, viewH);
        drawPrints(g2);                                                              // the Phantasm's bloody footprints         // blood, claw marks, papers, tipped furniture
        for (IronDoor d : ironDoors.getOrDefault(maps.getCurrentId(), Collections.<IronDoor>emptyList())) d.draw(g2, 0, 0);
        for (Cabinet c : cabinets.getOrDefault(maps.getCurrentId(), Collections.<Cabinet>emptyList())) c.drawSprite(g2);
        PlankBridge worldPlanks = planks.get(maps.getCurrentId());
        if (worldPlanks != null) worldPlanks.draw(g2, clock);               // bridges + loose planks, under the entities
        StoryItems worldItems = story.get(maps.getCurrentId());
        if (worldItems != null) worldItems.draw(g2, clock);                 // music box, radio, satchel, tape, batteries
        if (lib != null && maps.getCurrentId() == MapRegistry.LIBRARY) lib.draw(g2, clock);     // ladder, books, diary, vault, daylight at the exit
        if (maps.getCurrentId() == MapRegistry.HOSPITAL) hosp.drawBelow(g2);                    // the family at the bedside, filing cabinets

        // [LESSON: OOP 3 | Polymorphism]
        // One list of Entity references holds both monsters and the player.
        List<Entity> list = new ArrayList<>(map.getMonsters());
        list.add(player);

        // [LESSON: DSA | Sorting]
        // Sorts entities by feet Y so lower entities render in front.
        list.sort(Comparator.comparingDouble(Entity::getSortY));
        for (Entity e : list) {
            if (e == player && dec.hidden()) continue;
            if (e instanceof Monster) {                                      // monsters only show in the flashlight or at the edge of your sight
                float a = (float) monsterSeen((Monster) e);
                if (a <= 0.02f) continue;
                java.awt.Composite oc = g2.getComposite();
                if (a < 0.99f) g2.setComposite(java.awt.AlphaComposite.getInstance(java.awt.AlphaComposite.SRC_OVER, a));

                // [LESSON: OOP 3 | Polymorphism]
                // Dispatches draw to the actual entity type.
                e.draw(g2);
                g2.setComposite(oc);

            // [LESSON: OOP 3 | Polymorphism]
            // Draws the actual entity using its overridden method.
            } else e.draw(g2);
        }
        dec.drawWorld(g2, maps.getCurrentId(), clock, debug);
        if (maps.getCurrentId() == MapRegistry.HOSPITAL) hosp.drawAbove(g2);                   // the Phantasm
        autophobia.draw(g2);                                                // the harmless jumpscare body (on top of the player)
        for (Cabinet c : cabinets.getOrDefault(maps.getCurrentId(), Collections.<Cabinet>emptyList())) c.drawOverlay(g2, c == nearCabinet, clock);

        if (debug) {
            map.renderDebug(g2, cx, cy, viewW, viewH);
            int t = GameMap.TILE;
            g2.setFont(GameFonts.ui(9));
            for (int r = cy / t; r <= (cy + viewH) / t; r++)
                for (int c = cx / t; c <= (cx + viewW) / t; c++) {
                    g2.setColor(new Color(255, 255, 255, 28));
                    g2.drawRect(c * t, r * t, t, t);
                    g2.setColor(new Color(255, 255, 255, 110));
                    g2.drawString(c + "," + r, c * t + 3, r * t + 11);
                }
            g2.setColor(new Color(255, 80, 255));
            for (Cabinet c : cabinets.getOrDefault(maps.getCurrentId(), Collections.<Cabinet>emptyList())) g2.draw(c.bounds);
            g2.setColor(new Color(80, 255, 255));
            for (IronDoor d : ironDoors.getOrDefault(maps.getCurrentId(), Collections.<IronDoor>emptyList())) g2.draw(d.bounds);
            g2.setColor(Color.GREEN);
            Rectangle2D h = player.getHitbox();
            g2.draw(h);
            g2.setColor(Color.ORANGE);
            for (Monster m : map.getMonsters()) g2.draw(m.getHitbox());
            for (Noise n : noises) {
                double r = n.getRadius() * (0.3 + 0.7 * n.getProgress());
                g2.setColor(new Color(255, 255, 120, (int) (160 * (1 - n.getProgress()))));
                g2.draw(new Ellipse2D.Double(n.getX() - r, n.getY() - r, 2 * r, 2 * r));
            }
        }
        g2.setTransform(base);

        PlankBridge lightPb = planks.get(maps.getCurrentId());          // light and the flashlight beam pass over the open gaps of floor 2
        Lighting.seeThrough = lightPb == null ? null : lightPb::isVoid;

        if (maps.getCurrentId() != MapRegistry.HOSPITAL) {                // cold blue-green grade, warm light pools, fog and dust in the beam
            double psx = (player.getX() - camX) * ZOOM, psy = (player.getY() - 20 - camY) * ZOOM;
            boolean bo = player.isFlashlightOn() && player.isAlive();
            atmo.drawGrade(g2, SCREEN_W, SCREEN_H, psx, psy, bo, aimAngle, map.getLights(), camX, camY);
        }
        double chestX = player.getX(), chestY = player.getY() - 20;
        lighting.render(g2, SCREEN_W, SCREEN_H, map.getCollision(), camX, camY, ZOOM, chestX, chestY, lightX, lightY, aimAngle,
                player.isFlashlightOn(), player.getBattery(), withObjectGlow(map.getLights()));

        lighting.renderFlashlightBeam(g2, SCREEN_W, SCREEN_H, map.getCollision(), camX, camY, ZOOM, lightX, lightY, aimAngle,
                player.isFlashlightOn(), player.getBattery());

        drawBeacons(g2);
        if (maps.getCurrentId() != MapRegistry.HOSPITAL) {                // smoke drifts over the dark too, so it is seen
            atmo.setFogSeed(maps.getCurrentId());
            atmo.drawFogBanks(g2, camX, camY, ZOOM, SCREEN_W, SCREEN_H);
            atmo.drawFogAndDust(g2, SCREEN_W, SCREEN_H, (player.getX() - camX) * ZOOM, (player.getY() - 20 - camY) * ZOOM,
                    player.isFlashlightOn() && player.isAlive(), aimAngle);
        }
        drawVignette(g2);
        if (maps.getCurrentId() != MapRegistry.HOSPITAL) atmo.drawEdge(g2, SCREEN_W, SCREEN_H);      // eyes at the edge, low-health throb

        PlankBridge arrowPb = planks.get(maps.getCurrentId());          // arrow pointing down at the exit hatch (after the lighting, so it is always visible)
        if (arrowPb != null) arrowPb.drawHatchPointer(g2, camX, camY, ZOOM, SCREEN_W, SCREEN_H, clock);
        if (leap != null) leap.drawMonsterMarker(g2, camX, camY, ZOOM, SCREEN_W, SCREEN_H);
        if (lib != null && maps.getCurrentId() == MapRegistry.LIBRARY) lib.drawPointer(g2, camX, camY, ZOOM, SCREEN_W, SCREEN_H, clock);   // arrow to the open exit
        if (maps.getCurrentId() == MapRegistry.HOSPITAL) hosp.drawPointer(g2, camX, camY, ZOOM);                                             // arrow along the route
    }

    private void drawVignette(Graphics2D g2) {
        double r = Math.hypot(SCREEN_W, SCREEN_H) * 0.55;
        Point2D c = new Point2D.Double(SCREEN_W / 2.0, SCREEN_H / 2.0);
        g2.setPaint(new RadialGradientPaint(c, (float) r, new float[] {0.45f, 1f},
                new Color[] {new Color(0, 0, 0, 0), new Color(0, 0, 0, 150)}));
        g2.fillRect(0, 0, SCREEN_W, SCREEN_H);
        if (threat > 0.02) {
            double pulse = 0.65 + 0.35 * Math.sin(clock * (5 + 9 * threat));
            int a = (int) Math.min(200, 190 * threat * pulse);
            g2.setPaint(new RadialGradientPaint(c, (float) r, new float[] {0.5f, 1f},
                    new Color[] {new Color(140, 0, 0, 0), new Color(140, 0, 0, a)}));
            g2.fillRect(0, 0, SCREEN_W, SCREEN_H);
        }
    }

    /** Spare batteries carried (F swaps one in when the flashlight is dead). */
    private void drawBatteries(Graphics2D g) {
        if (batteriesCarried <= 0) return;
        Object oldInterp = g.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        int x = 224, y = 128, w = 112, h = 34;
        g.setColor(new Color(0, 0, 0, 150));
        g.fillRoundRect(x - 6, y - 4, w, h, 10, 10);
        BufferedImage icon = StoryItems.batteryIcon();
        if (icon != null) g.drawImage(icon, x + 4, y - 1, 12, 30, null);
        else { g.setColor(new Color(220, 140, 30)); g.fillRect(x + 4, y + 2, 12, 24); }
        g.setFont(normalFont);
        g.setColor(new Color(230, 220, 195));
        g.drawString("x " + batteriesCarried + "   (F)", x + 28, y + 18);
        if (oldInterp != null) g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, oldInterp);
    }

    /** Small "planks carried" badge under the key tray. */
    private void drawPlanks(Graphics2D g) {
        if (planksCarried <= 0 && maps.getCurrentId() != MapRegistry.FLOOR_2) return;
        Object oldInterp = g.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        int x = 224, y = 90, w = 112, h = 34;
        g.setColor(new Color(0, 0, 0, 150));
        g.fillRoundRect(x - 6, y - 4, w, h, 10, 10);
        BufferedImage icon = PlankBridge.icon();
        if (icon != null) g.drawImage(icon, x, y + 2, 64, 17, null);
        else { g.setColor(new Color(92, 66, 42)); g.fillRect(x, y + 2, 64, 17); }
        g.setFont(normalFont);
        g.setColor(new Color(230, 220, 195));
        g.drawString("x " + planksCarried, x + 72, y + 18);
        if (oldInterp != null) g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, oldInterp);
    }

    /** Carried keys next to the HP bars, plus a "you found a key" card for a few seconds after a drop. */
    private void drawKeys(Graphics2D g) {
        Object oldInterp = g.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        int floor = maps.getCurrentId();
        int doors = ironDoors.getOrDefault(floor, Collections.<IronDoor>emptyList()).size();
        int x = 224;
        for (int i = 0; i < doors; i++) {
            BufferedImage img = keyImg[i % 2];
            if (img == null || !heldKeys.contains(keyId(floor, i))) continue;
            int h = 54, w = Math.max(1, img.getWidth() * h / img.getHeight());
            g.setColor(new Color(0, 0, 0, 150));
            g.fillRoundRect(x - 6, 14, w + 12, h + 12, 10, 10);
            g.drawImage(img, x, 20, w, h, null);
            x += w + 18;
        }
        if (keyPopupT > 0 && keyImg[keyPopupIdx % 2] != null) {
            BufferedImage img = keyImg[keyPopupIdx % 2];
            float fade = (float) Math.min(1.0, keyPopupT / 0.6);
            int h = 84, w = Math.max(1, img.getWidth() * h / img.getHeight());
            int bw = 300, bh = 104, bx = SCREEN_W / 2 - bw / 2, by = 96;
            java.awt.Composite old = g.getComposite();
            g.setComposite(java.awt.AlphaComposite.getInstance(java.awt.AlphaComposite.SRC_OVER, fade));
            g.setColor(new Color(0, 0, 0, 205));
            g.fillRoundRect(bx, by, bw, bh, 14, 14);
            g.setColor(new Color(220, 200, 150));
            g.drawRoundRect(bx, by, bw, bh, 14, 14);
            g.drawImage(img, bx + 18, by + 10, w, h, null);
            g.setFont(normalFont);
            g.drawString(keyName(keyPopupIdx).toUpperCase() + " KEY", bx + 80, by + 40);
            g.setFont(smallFont);
            g.setColor(new Color(190, 180, 160));
            g.drawString(keyPopupLines[0], bx + 80, by + 62);
            g.drawString(keyPopupLines[1], bx + 80, by + 80);
            g.setComposite(old);
        }
        if (oldInterp != null) g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, oldInterp);
    }

    private void drawHud(Graphics2D g, String prompt) {
        g.setFont(smallFont);
        for (int i = 0; i < 3; i++) {                                              // three hearts (your art), the last one throbs
            double beat = i == hearts - 1 && hearts == 1 ? 1 + 0.12 * Math.sin(clock * 9) : 1;
            BufferedImage hi = i < hearts ? imgHeartFull : imgHeartEmpty;
            if (hi != null) {
                int hh = (int) (26 * beat), hw = hh * hi.getWidth() / hi.getHeight();
                g.drawImage(hi, 22 + i * 34 + (34 - hw) / 2 - 2, 20 + (26 - hh) / 2, hw, hh, null);
            } else {
                double sz = 20 * beat;
                drawHeart(g, 24 + i * 30 - (sz - 20) / 2, 22 - (sz - 20) / 2, sz, i < hearts);
            }
        }
        boolean low = player.getBattery() < 30;
        imgBar(g, 20, 54, 218, player.getStamina() / 100.0, imgFillYellow, "STAMINA", new Color(200, 190, 90));
        imgBar(g, 20, 92, 218, player.getBattery() / 100.0, low ? imgFillRed : imgFillBlue, player.isFlashlightOn() ? "FLASHLIGHT (ON)" : "FLASHLIGHT",
                low ? new Color(200, 80, 60) : new Color(120, 190, 230));

        UI.Progress prog = progress();
        String goal = "Goal: " + (chase != null ? "ESCAPE THE PHANTASM - match the keys!" : chaseArmed ? "It is coming... RUN for the stairs!" : ui.objective(prog)), sub = ui.progressLine(prog);
        int boxW = Math.max(300, g.getFontMetrics().stringWidth(goal) + 24), boxX = SCREEN_W - boxW - 14;
        g.setColor(new Color(0, 0, 0, 150));
        g.fillRect(boxX, 14, boxW, 62);
        g.setColor(new Color(215, 205, 185));
        g.drawString(maps.current().getName(), boxX + 8, 32);
        g.setColor(new Color(200, 170, 110));
        g.drawString(goal, boxX + 8, 50);
        if (!sub.isEmpty()) { g.setColor(new Color(150, 145, 130)); g.drawString(sub, boxX + 8, 68); }
        if (mapOn && maps.getCurrentId() != MapRegistry.HOSPITAL && chase == null && leap == null)      // the explored-structure map, top right under the goal
            minimap.draw(g, maps.getCurrentId(), maps.current().getCollision(), (int) (player.getX() / GameMap.TILE), (int) (player.getY() / GameMap.TILE), SCREEN_W - 14 - 180, 90, 180, mapMarkers());

        if (graceT > 0 && graceT < 58 && !wake.active() && maps.getCurrentId() != MapRegistry.HOSPITAL) {       // the first minute: a reminder of the controls
            String tip = "W A S D move  -  SHIFT run  -  C crouch  -  E interact  -  F flashlight  -  Q inventory  -  M map  -  ESC pause + controls";
            g.setFont(smallFont);
            int tw = g.getFontMetrics().stringWidth(tip);
            g.setColor(new Color(0, 0, 0, (int) (120 * Math.min(1, graceT / 4))));
            g.fillRoundRect((SCREEN_W - tw) / 2 - 12, SCREEN_H - 40, tw + 24, 26, 10, 10);
            g.setColor(new Color(215, 205, 185, (int) (255 * Math.min(1, graceT / 4))));
            g.drawString(tip, (SCREEN_W - tw) / 2, SCREEN_H - 22);
        }
        if (prompt != null) {
            g.setFont(normalFont);
            g.setColor(new Color(0, 0, 0, 170));
            g.fillRoundRect(SCREEN_W / 2 - 170, SCREEN_H - 150, 340, 34, 10, 10);
            g.setColor(Color.WHITE);
            centered(g, "(E) " + prompt, SCREEN_H - 127);
        }
        g.setFont(smallFont);
        g.setColor(new Color(140, 135, 120));
        g.drawString("H dark on   L dark off   ` debug", 14, SCREEN_H - 12);
        if (debug) {
            g.setColor(new Color(255, 120, 120));
            g.drawString("DEBUG: tile labels = col,row | you stand on " + (int) (player.getX() / GameMap.TILE) + "," + (int) (player.getY() / GameMap.TILE)
                    + " | K = test cabinet, J = test iron door", 14, 110);
        }
    }

    private static void bar(Graphics2D g, int x, int y, int width, double fraction, Color back, Color fill, String label) {
        g.setColor(back);
        g.fillRect(x, y, width, 14);
        g.setColor(fill);
        g.fillRect(x, y, (int) (width * Math.max(0, Math.min(1, fraction))), 14);
        g.setColor(Color.WHITE);
        g.drawString(label, x + 4, y + 12);
    }

    private void centered(Graphics2D g, String s, int y) {
        FontMetrics fm = g.getFontMetrics();
        g.drawString(s, (SCREEN_W - fm.stringWidth(s)) / 2, y);
    }

    private void drawCenterMessage(Graphics2D g, String title, String sub, Color shade, Color titleColor) {
        g.setColor(shade);
        g.fillRect(0, 0, SCREEN_W, SCREEN_H);
        g.setFont(titleFont);
        g.setColor(titleColor);
        centered(g, title, SCREEN_H / 2);
        g.setFont(normalFont);
        g.setColor(new Color(190, 180, 160));
        centered(g, sub, SCREEN_H / 2 + 50);
    }

    public KeyHandler getKeys() {
        return keys;
    }
}
