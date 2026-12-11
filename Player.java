package filecode;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import javax.imageio.ImageIO;

/**
 * The playable Boy/Girl. Input is pushed in through setInput() so the class stays decoupled from Swing.
 * Moving makes Noise (footsteps) that monsters can hear; the panel collects it with drainNoises().
 */
// [LESSON: OOP 2 | Inheritance]
// Reuses accessible behavior from Entity; this class specializes that parent type.
public class Player extends Entity {

    /** Rows of the sprite atlas are action * 4 + atlasDirection. */
    public enum Action { IDLE, WALK, RUN, FLASHLIGHT, CROUCH, DEATH }

    /**
     * The two playable characters and their sprite sheets. Each sheet is a grid of equal cells, 24 rows = 6 actions x 4 directions
     * (row = action * 4 + 0 front / 1 back / 2 and 3 = the two sides), columns = animation frames.
     *   BOY : 8 columns of 50 x 69      GIRL: 7 columns of 61 x 71
     * Action blocks in both sheets: IDLE(1 frame), WALK, RUN, FLASHLIGHT (walking with the torch out), CROUCH (2 frames),
     * and the last block (4 frames: standing -> crouched down) which is used for DEATH.
     * swapSides: in these blocks of the BOY sheet the side rows are the other way round (row 2 faces RIGHT, row 3 faces LEFT).
     */
    public enum Survivor {
        BOY("Boy", "/assets/sprites/boy.png", 50, 69,
                new int[] {1, 8, 8, 8, 2, 4}, new boolean[] {false, true, true, false, false, false}),
        GIRL("Girl", "/assets/sprites/girl.png", 61, 71,
                new int[] {1, 7, 7, 7, 2, 4}, new boolean[6]);

        // [LESSON: OOP 1 | Encapsulation]
        // Private state; related fields are managed within this class.
        private final String displayName, atlasPath;
        private final int cellW, cellH;

        // [LESSON: DSA | Array]
        // frames stores indexed int data in a fixed-length array.
        private final int[] frames;            // frames per action (same for all 4 directions)

        // [LESSON: DSA | Array]
        // swapSides stores indexed boolean data in a fixed-length array.
        private final boolean[] swapSides;     // per action: side rows are LEFT/RIGHT swapped in the art

        Survivor(String displayName, String atlasPath, int cellW, int cellH, int[] frames, boolean[] swapSides) {
            this.displayName = displayName;
            this.atlasPath = atlasPath;
            this.cellW = cellW;
            this.cellH = cellH;
            this.frames = frames;
            this.swapSides = swapSides;
        }

        public String getDisplayName() {
            return displayName;
        }
        public String getAtlasPath() {
            return atlasPath;
        }
        public int getCellW() {
            return cellW;
        }
        public int getCellH() {
            return cellH;
        }
        public int frameCount(Action a, Direction d) {
            return frames[a.ordinal()];
        }
        public boolean sidesSwapped(Action a) {
            return swapSides[a.ordinal()];
        }
    }

    // ---------------------------------------------------------------- sprite sheet slicing (each sheet has its own cell size)
    // [LESSON: DSA | EnumMap]
    // Key-value collection specialized for enum keys.
    private static final EnumMap<Survivor, BufferedImage> SHEETS = new EnumMap<>(Survivor.class);

    private static synchronized BufferedImage sheet(Survivor s) {
        BufferedImage img = SHEETS.get(s);
        if (img == null && !SHEETS.containsKey(s)) {
            try (InputStream in = Player.class.getResourceAsStream(s.getAtlasPath())) {
                img = in == null ? null : ImageIO.read(in);
            } catch (IOException e) {
                img = null;
            }
            if (img == null) System.err.println("[Player] missing sprite sheet " + s.getAtlasPath() + " (put it in src/assets/sprites/)");
            SHEETS.put(s, img);
        }
        return img;
    }

    /** Which sheet row to read for this action + direction (handles the swapped side rows). */
    public static int rowFor(Survivor s, Action a, Direction d) {
        int base = a.ordinal() * 4;
        boolean swap = s.sidesSwapped(a);
        switch (d) {
            case DOWN: return base;                              // front
            case UP:   return base + 1;                          // back
            case LEFT: return base + (swap ? 3 : 2);
            default:   return base + (swap ? 2 : 3);             // RIGHT
        }
    }

    /** Cuts `count` frames out of one row of the survivor's sheet. A missing sheet gives magenta placeholder boxes. */
    public static BufferedImage[] sliceRow(Survivor s, int row, int count) {
        BufferedImage sh = sheet(s);

        // [LESSON: DSA | Array]
        // out stores indexed BufferedImage data in a fixed-length array.
        BufferedImage[] out = new BufferedImage[count];
        for (int i = 0; i < count; i++) {
            BufferedImage f = new BufferedImage(s.getCellW(), s.getCellH(), BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = f.createGraphics();
            if (sh != null && (i + 1) * s.getCellW() <= sh.getWidth() && (row + 1) * s.getCellH() <= sh.getHeight()) {
                g.drawImage(sh.getSubimage(i * s.getCellW(), row * s.getCellH(), s.getCellW(), s.getCellH()), 0, 0, null);
            } else {
                g.setColor(java.awt.Color.MAGENTA);
                g.drawRect(2, 2, s.getCellW() - 5, s.getCellH() - 5);
            }
            g.dispose();
            out[i] = f;
        }
        return out;
    }

    public static final double SPRITE_SCALE = 1.15;  // 96px atlas cell -> ~110px on screen (character ~1.3 tiles tall)
    private static final double WALK = 120, RUN = 205, CROUCH = 56;   // pixels per second (tile = 50px)

    private final Survivor type;

    // [LESSON: DSA | 2D array]
    // anims stores indexed Animation data in nested arrays.
    private final Animation[][] anims = new Animation[Action.values().length][4];
    private Action current = Action.IDLE;
    private Direction currentDir = Direction.DOWN;

    private double inX, inY;
    private boolean wantRun, wantCrouch;
    private boolean moving, running;
    private boolean crouchingNow;
    private boolean frozen;                // true while searching a cabinet
    private int ironKeys;
    private boolean flashlightOn;
    private double battery = 100;
    private boolean batteryDepleted;
    private double stamina = 100;
    private boolean exhausted;
    private double invulnerable;
    private double deathTimer;
    private double stepTimer;

    // [LESSON: DSA | ArrayList]
    // Resizable, ordered list.
    private final List<Noise> pendingNoises = new ArrayList<>();

    public Player(Survivor type, double x, double y) {
        // [LESSON: OOP 2 | Inheritance]
        // Calls the Entity constructor to initialize shared character state.
        super(x, y, WALK, 100, 22, 16);
        this.type = type;
        for (Action a : Action.values()) {
            double ft = a == Action.RUN ? 0.075 : a == Action.DEATH ? 0.22 : a == Action.CROUCH ? 0.3 : a == Action.IDLE ? 0.33 : 0.12;
            for (Direction d : Direction.values())
                anims[a.ordinal()][d.ordinal()] = new Animation(
                        sliceRow(type, rowFor(type, a, d), type.frameCount(a, d)), ft, a != Action.DEATH);
        }
    }

    public void setInput(double dx, double dy, boolean run, boolean crouch) {
        this.inX = dx;
        this.inY = dy;
        this.wantRun = run;
        this.wantCrouch = crouch;
    }

    public void toggleFlashlight() {
        if (flashlightOn) flashlightOn = false;
        else if (!batteryDepleted && battery > 5) flashlightOn = true;
    }

    // [LESSON: OOP 3 | Polymorphism]
    // Overrides inherited behavior.
    @Override public void update(double dt, CollisionMap map) {
        if (invulnerable > 0) invulnerable -= dt;
        if (!isAlive()) {
            deathTimer += dt;
            select(Action.DEATH, getFacing());
            anims[Action.DEATH.ordinal()][getFacing().ordinal()].update(dt);
            return;
        }
        // the flashlight drains while on and slowly recovers while off
        if (flashlightOn) {
            battery -= (100.0 / 180.0) * dt;                 // 3 minutes of continuous light
            if (battery <= 0) { battery = 0; flashlightOn = false; batteryDepleted = true; }
        } else {
            battery = Math.min(100, battery + (100.0 / 30.0) * dt);   // full recharge in 30 seconds
            if (batteryDepleted && battery >= 20) batteryDepleted = false;
        }

        if (frozen) { inX = 0; inY = 0; wantRun = false; wantCrouch = false; }   // searching: no moving, sprinting or crouching
        moving = inX != 0 || inY != 0;
        boolean crouching = wantCrouch;
        crouchingNow = crouching;
        running = wantRun && moving && !crouching && !exhausted && stamina > 0;
        if (running) stamina = Math.max(0, stamina - 22 * dt);
        else stamina = Math.min(100, stamina + (moving ? 8 : 16) * dt);
        if (stamina <= 0) exhausted = true;
        if (exhausted && stamina >= 25) exhausted = false;

        setSpeed(crouching ? CROUCH : running ? RUN : WALK);
        if (moving) {
            double len = Math.hypot(inX, inY);
            moveWithCollision(map, inX / len * getSpeed() * dt, inY / len * getSpeed() * dt);
            if (inX != 0 && inY == 0) setFacing(inX < 0 ? Direction.LEFT : Direction.RIGHT);
            else if (inY != 0 && inX == 0) setFacing(inY < 0 ? Direction.UP : Direction.DOWN);
            else if (getFacing() == Direction.UP || getFacing() == Direction.DOWN) setFacing(inX < 0 ? Direction.LEFT : Direction.RIGHT);
            makeFootsteps(dt, crouching);
        } else {
            stepTimer = 0;
        }

        Action next;
        if (crouching) next = Action.CROUCH;
        else if (running) next = Action.RUN;
        else if (flashlightOn) next = Action.FLASHLIGHT;
        else if (moving) next = Action.WALK;
        else next = Action.IDLE;
        select(next, getFacing());
        Animation a = anims[next.ordinal()][getFacing().ordinal()];
        // walking-type animations only advance while moving; idle breathes continuously
        if (next == Action.IDLE || moving) a.update(dt);
    }

    private void makeFootsteps(double dt, boolean crouching) {
        double interval = crouching ? 0.8 : running ? 0.28 : 0.5;
        double radius = getNoiseRadius();
        stepTimer -= dt;
        if (stepTimer <= 0) {
            pendingNoises.add(new Noise(getX(), getY(), radius));
            stepTimer = interval;
        }
    }

    /** Hands over (and clears) the noises made since the last call. */
    public List<Noise> drainNoises() {
        List<Noise> out = new ArrayList<>(pendingNoises);
        pendingNoises.clear();
        return out;
    }

    private void select(Action a, Direction d) {
        if (a != current || d != currentDir) {
            current = a;
            currentDir = d;
            anims[a.ordinal()][d.ordinal()].reset();
        }
    }

    // [LESSON: OOP 3 | Polymorphism]
    // Overrides damage handling to add temporary invulnerability and reuse parent damage logic.
    @Override public void takeDamage(int amount) {
        if (invulnerable > 0) return;
        super.takeDamage(amount);
        invulnerable = 0.9;
    }

    @Override public void draw(Graphics2D g2) {
        if (invulnerable > 0 && isAlive() && ((int) (invulnerable * 14)) % 2 == 0) return;   // blink when hit
        BufferedImage img = anims[current.ordinal()][currentDir.ordinal()].frame();
        int w = (int) (img.getWidth() * SPRITE_SCALE), h = (int) (img.getHeight() * SPRITE_SCALE);
        int dx = (int) getX() - w / 2, dy = (int) getY() - h + (int) (4 * SPRITE_SCALE) + 2;
        Object old = g2.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g2.drawImage(img, dx, dy, w, h, null);
        if (old != null) g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, old);
    }

    public Survivor getType() {
        return type;
    }
    public boolean isMoving() {
        return moving;
    }
    public boolean isRunning() {
        return running;
    }
    public boolean isCrouching() {
        return crouchingNow;
    }

    // ---- searching: the player is completely frozen ----
    public void setFrozen(boolean frozen) {
        this.frozen = frozen;
    }
    public boolean isFrozen() {
        return frozen;
    }

    // ---- inventory ----
    public int getIronKeys() {
        return ironKeys;
    }
    public void addIronKey() {
        ironKeys++;
    }
    public boolean useIronKey() {
        if (ironKeys <= 0) return false;
        ironKeys--;
        return true;
    }

    // ---- flashlight origin: the narrow end of the cone starts LIGHT_FORWARD px in front of the chest ----
    public static final double LIGHT_FORWARD = 20, LIGHT_HEIGHT = 26;
    public double lightOriginX(double aim) {
        return getX() + Math.cos(aim) * LIGHT_FORWARD;
    }
    public double lightOriginY(double aim) {
        return getY() - LIGHT_HEIGHT + Math.sin(aim) * LIGHT_FORWARD;
    }

    /** How far (px) a monster can notice you right now. Walls and closed doors do NOT block it. */
    public double getNoiseRadius() {
        double t = GameMap.TILE;
        if (crouchingNow) return (moving ? 1.75 : 0.9) * t;   // crouch-walk : crouch-still
        if (running)      return 6.5 * t;                     // sprint  (was 10)
        if (moving)       return 3.5 * t;                     // walk    (was 5)
        return 2.0 * t;                                       // standing still (was 3)
    }
    public double getStamina() {
        return stamina;
    }
    public double getBattery() {
        return battery;
    }
    public boolean isFlashlightOn() {
        return flashlightOn;
    }
    public boolean isDeathAnimationDone() {
        return !isAlive() && deathTimer > 1.8;
    }
}
