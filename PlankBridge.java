package filecode;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * The broken floors of Floor002 - the whole point of that floor.
 *
 *   - HOLES below are gaps in the floor. Each one runs wall to wall across a hallway or a doorway, so there is NO way round it:
 *     the only way to the exit hatch is to bridge every gap, one after the other. They are solid until bridged.
 *   - PLANK_TILES are the loose planks lying around the floor. Stand next to one and press E to pick it up.
 *   - Face a gap from its edge (or from the end of a bridge you already built) and press E to lay a plank: it covers up to
 *     2 gap tiles in the direction you face, and those tiles become walkable (monsters can use them too).
 *     A gap that is 2 tiles deep needs 1 plank, a 4-tile one needs 2.
 *   - The planks are placed so that you always find enough of them BEFORE the gap that needs them. If you waste some
 *     (laying a plank across a dead end, for example) and would get stuck, a spare plank turns up near you (see rescueIfStuck).
 *   - Laying a plank is noisy (GamePanel adds the Noise).
 *
 * The holes are drawn here in code (a dark void with splintered edges), so no tiles have to be repainted in Tiled.
 * Sprites: assets/sprites/plank_1.png ... plank_5.png (horizontal, 100 px long). Missing files fall back to plain brown boards.
 */
public final class PlankBridge {
    public enum Result { NONE, PICKED_UP, PLACED, NO_PLANK, LEAP, HOP }

    /**
     * Every gap: {col, row, width, height} in TILES. Only the free tiles inside the rectangle become gap; walls inside it
     * stay walls. Each one runs wall to wall across a hallway or doorway, so it is mandatory. Listed in the order you meet
     * them on the way to the hatch; a 2-tile-deep gap needs 1 plank, a 4-tile-deep one needs 2.
     */
    // [LESSON: OOP 1 | Encapsulation]
    // Private state; related fields are managed within this class.
    // [LESSON: DSA | 2D array]
    // HOLES stores indexed int data in nested arrays.
    private static final int[][] HOLES = {
        {16, 16, 12, 2},        // 1  the hall below the north rooms
        {24, 11, 6,  2},        // 2
        {20,  1, 2, 10},        // 3  the long corridor west
        {11,  8, 4,  7},        // 4  collapsed floor: 4 deep = 2 planks
        { 1, 16, 10, 2},        // 5  west rooms
        { 1, 21, 14, 2},        // 6
        { 9, 25, 6,  2},        // 7
        { 9, 29, 6,  2},        // 8
        { 9, 33, 6,  2},        // 9
        { 1, 39, 14, 2},        // 10
        { 1, 55, 11, 2},        // 11 in front of the door to the last room
        {13, 58, 2,  6}         // 12 the last room: the hatch is on the far side
    };

    /** Where you arrive and where the hatch is (tiles). Keep in sync with Floor002 (spawn tile, EXIT_DOWN). */
    private static final Point SPAWN_TILE = new Point(35, 56);
    private static final Rectangle EXIT_TILES = new Rectangle(19, 58, 3, 2);

    /**
     * Loose planks (tile col, row): 12 of them, ONE LESS than the 13 the gaps need, on purpose. The last gap can never be
     * bridged: you have to take the leap of faith (LeapScene). Spread so the supply always runs ahead of the gaps.
     */
    // [LESSON: DSA | 2D array]
    // PLANK_TILES stores indexed int data in nested arrays.
    private static final int[][] PLANK_TILES = {
        {59, 37}, {29, 60},                     // the start of the floor
        {32, 12}, {26,  7},
        {16,  4}, {16,  9}, {13,  5},
        { 6,  6},
        { 7, 19}, {12, 19},
        { 2, 33},
        { 4, 47}
    };
    public static final int PLANKS_ON_FLOOR = PLANK_TILES.length;

    private static final int NEAR_STEPS = 18;                 // walking distance (tiles) within which a loose plank counts as "at hand"
    private static final int REACH = 22;                      // px around a loose plank within which E picks it up

    private static final class Hole {
        final Rectangle rect;                                  // tiles
        Point entry, exit;                                     // the walkable tiles just before / after it on the way to the hatch
        boolean crossed;                                       // walking from entry to exit needs no more planks
        Hole(int[] d) {
            rect = new Rectangle(d[0], d[1], d[2], d[3]);
        }
    }

    private static final class Pickup {
        final double x, y, angle;
        final int variant;
        boolean taken;
        Pickup(double x, double y, double angle, int variant) {
            this.x = x;
            this.y = y;
            this.angle = angle;
            this.variant = variant;
        }
    }

    private static final class Piece {
        final Rectangle area;                                  // px
        final boolean horizontal;
        final int v1, v2;
        Piece(Rectangle area, boolean horizontal, int v1, int v2) {
            this.area = area;
            this.horizontal = horizontal;
            this.v1 = v1;
            this.v2 = v2;
        }
    }

    // ---------------------------------------------------------------- sprites
    // [LESSON: DSA | Array]
    // horiz stores indexed BufferedImage data in a fixed-length array.
    private static BufferedImage[] horiz, vert;

    private static synchronized void loadSprites() {
        if (horiz != null) return;
        horiz = new BufferedImage[5];
        vert = new BufferedImage[5];
        for (int i = 0; i < 5; i++) {
            BufferedImage b = Cabinet.loadSprite("/assets/sprites/plank_" + (i + 1) + ".png");
            horiz[i] = b;
            vert[i] = b == null ? null : rotate90(b);
        }
    }

    private static BufferedImage rotate90(BufferedImage src) {
        BufferedImage out = new BufferedImage(src.getHeight(), src.getWidth(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        AffineTransform at = new AffineTransform();
        at.translate(src.getHeight(), 0);
        at.rotate(Math.PI / 2);
        g.drawImage(src, at, null);
        g.dispose();
        return out;
    }

    /** A plank picture for the HUD (may be null if the PNGs are missing). */
    public static BufferedImage icon() {
        loadSprites();
        return horiz[2];
    }

    // ---------------------------------------------------------------- state
    private static final Color VOID = new Color(3, 2, 3), LIP = new Color(66, 47, 30), LIP_SHADE = new Color(12, 8, 6);

    private final int cols, rows;

    // [LESSON: DSA | 2D array]
    // holeId stores indexed int data in nested arrays.
    private final int[][] holeId;

    // [LESSON: DSA | 2D array]
    // hole stores indexed boolean data in nested arrays.
    private final boolean[][] hole, bridged, baseSolid;       // baseSolid: walls (doors count as open) as they were before the gaps

    // [LESSON: DSA | ArrayList]
    // Resizable, ordered list.
    private final List<Hole> holes = new ArrayList<>();
    private final List<Hole> chain = new ArrayList<>();       // the gaps in the order you cross them
    private final List<Pickup> pickups = new ArrayList<>();
    private final List<Piece> pieces = new ArrayList<>();
    private final Random rng;
    private Pickup near;
    private boolean recheck;
    private int idle;

    public PlankBridge(GameMap gm, Random rng) {
        this.rng = rng;
        CollisionMap col = gm.getCollision();
        cols = col.getCols();
        rows = col.getRows();
        holeId = new int[rows][cols];
        for (int[] row : holeId) java.util.Arrays.fill(row, -1);
        hole = new boolean[rows][cols];
        bridged = new boolean[rows][cols];
        baseSolid = new boolean[rows][cols];
        for (int r = 0; r < rows; r++)
            for (int c = 0; c < cols; c++) baseSolid[r][c] = col.isSolidTile(c, r) && col.getDoorAt(c, r) == null;
        int t = GameMap.TILE, tiles = 0;
        for (int[] d : HOLES) {
            Hole h = new Hole(d);
            int id = holes.size();
            holes.add(h);
            for (int r = h.rect.y; r < h.rect.y + h.rect.height; r++)
                for (int c = h.rect.x; c < h.rect.x + h.rect.width; c++)
                    if (c >= 0 && r >= 0 && c < cols && r < rows && !baseSolid[r][c]) { hole[r][c] = true; holeId[r][c] = id; col.setSolid(c, r, true); tiles++; }
        }
        computeChain();
        for (int[] p : PLANK_TILES)
            pickups.add(new Pickup(p[0] * t + t / 2.0 + rng.nextInt(11) - 5, p[1] * t + t / 2.0 + rng.nextInt(11) - 5,
                    (rng.nextDouble() - 0.5) * 0.7, rng.nextInt(5)));
        System.out.println("[PlankBridge] " + holes.size() + " broken floors (" + tiles + " tiles), " + pickups.size() + " loose planks on " + gm.getName());
    }

    // ---------------------------------------------------------------- where story items may lie (see StoryItems)
    /**
     * Steps from the spawn (gaps counted as walkable) to every tile you can reach WITHOUT crossing the last gap, or -1.
     * Gap tiles, tiles next to a gap and the hatch itself are -1 too, so nothing lies where you cannot stand.
     */
    public int[][] itemSpots() {
        // [LESSON: DSA | 2D array]
        // d stores indexed int data in nested arrays.
        int[][] d = new int[rows][cols];
        for (int[] row : d) java.util.Arrays.fill(row, -1);
        Hole last = chain.isEmpty() ? null : chain.get(chain.size() - 1);

        // [LESSON: DSA | ArrayDeque]
        // FIFO queue of grid coordinates for breadth-first exploration.
        ArrayDeque<int[]> q = new ArrayDeque<>();
        d[SPAWN_TILE.y][SPAWN_TILE.x] = 0;
        q.add(new int[] {SPAWN_TILE.x, SPAWN_TILE.y});

        // [LESSON: DSA | Array]
        // dx stores indexed int data in a fixed-length array.
        int[] dx = {1, -1, 0, 0}, dy = {0, 0, 1, -1};
        while (!q.isEmpty()) {
            // [LESSON: DSA | Array]
            // cur stores indexed int data in a fixed-length array.
            int[] cur = q.poll();
            for (int k = 0; k < 4; k++) {
                int nx = cur[0] + dx[k], ny = cur[1] + dy[k];
                if (nx < 0 || ny < 0 || nx >= cols || ny >= rows || baseSolid[ny][nx] || d[ny][nx] != -1) continue;
                if (hole[ny][nx] && holes.get(holeId[ny][nx]) == last) continue;
                d[ny][nx] = d[cur[1]][cur[0]] + 1;
                q.add(new int[] {nx, ny});
            }
        }
        for (int r = 0; r < rows; r++)
            for (int c = 0; c < cols; c++) {
                boolean nearHole = hole[r][c] || (r > 0 && hole[r - 1][c]) || (r + 1 < rows && hole[r + 1][c])
                        || (c > 0 && hole[r][c - 1]) || (c + 1 < cols && hole[r][c + 1]);
                if (nearHole || EXIT_TILES.contains(c, r)) d[r][c] = -1;
            }
        return d;
    }

    /** True for a gap tile that is still open: solid to walk on, but light and the flashlight beam pass over it. */
    public boolean isVoid(int c, int r) {
        return c >= 0 && r >= 0 && c < cols && r < rows && hole[r][c] && !bridged[r][c];
    }

    /** Tiles of the loose planks (taken or not), so other items keep away from them. */
    public List<Point> loosePlankTiles() {
        List<Point> l = new ArrayList<>();
        int t = GameMap.TILE;
        for (Pickup k : pickups) l.add(new Point((int) Math.floor(k.x / t), (int) Math.floor(k.y / t)));
        return l;
    }

    // ---------------------------------------------------------------- progress (for the quest)
    public int holeCount() {
        return chain.size();
    }

    public int crossedCount() {
        int n = 0;
        for (Hole h : chain) if (h.crossed) n++;
        return n;
    }

    /** True once every gap has a finished bridge: the way to the hatch is open. */
    public boolean allCrossed() {
        return crossedCount() == chain.size();
    }

    // ---------------------------------------------------------------- interaction
    /**
     * Call every frame: finds the loose plank in reach (for the prompt, the highlight and E).
     * @return true if a spare plank was just dropped near the player because they could no longer finish the floor
     */
    public boolean update(Player p, CollisionMap col, int carried) {
        near = null;
        double best = Double.MAX_VALUE;
        Rectangle2D hb = p.getHitbox();
        for (Pickup k : pickups) {
            if (k.taken) continue;
            Rectangle2D zone = new Rectangle2D.Double(k.x - 25 - REACH, k.y - 25 - REACH, 50 + 2 * REACH, 50 + 2 * REACH);
            if (!zone.intersects(hb)) continue;
            double d = Math.hypot(k.x - hb.getCenterX(), k.y - hb.getCenterY());
            if (d < best) { best = d; near = k; }
        }
        if (carried <= 0 && ++idle >= 120) recheck = true;      // out of planks: look every 2 s whether the player is stuck
        if (carried > 0) idle = 0;
        if (recheck) { recheck = false; idle = 0; return rescueIfStuck(p, carried); }
        return false;
    }

    /** {col, row, dCol, dRow} of the first unbridged hole tile within 2 tiles in the facing direction, or null. */
    private int[] holeAhead(Player p, CollisionMap col) {
        int dc = 0, dr = 0;
        switch (p.getFacing()) {
            case LEFT:  dc = -1; break;
            case RIGHT: dc = 1; break;
            case UP:    dr = -1; break;
            default:    dr = 1;
            break;
        }
        Rectangle2D hb = p.getHitbox();
        int pc = (int) Math.floor(hb.getCenterX() / GameMap.TILE), pr = (int) Math.floor(hb.getCenterY() / GameMap.TILE);
        for (int k = 1; k <= 2; k++) {
            int c = pc + dc * k, r = pr + dr * k;
            if (c < 0 || r < 0 || c >= cols || r >= rows) return null;
            if (hole[r][c] && !bridged[r][c]) return new int[] {c, r, dc, dr};
            if (col.isSolidTile(c, r)) return null;                // a wall (or something solid) is in the way
        }
        return null;
    }

    public boolean hasTarget(Player p, CollisionMap col) {
        return near != null || holeAhead(p, col) != null;
    }

    public String prompt(Player p, CollisionMap col, int carried) {
        if (near != null) return "Pick up plank";

        // [LESSON: DSA | Array]
        // h stores indexed int data in a fixed-length array.
        int[] h = holeAhead(p, col);
        if (h != null) return canHop(h) ? "Jump across the gap" : canLeap(h) ? "Take the leap of faith" : carried > 0 ? "Lay a plank across the gap" : "A hole in the floor (needs a plank)";
        return null;
    }

    /** E pressed. PICKED_UP / PLACED change the player's plank count (GamePanel does that); NO_PLANK = facing a hole with none. */
    public Result interact(Player p, CollisionMap col, int carried) {
        if (near != null) { near.taken = true; near = null; return Result.PICKED_UP; }
        int[] h = holeAhead(p, col);
        if (h == null) return Result.NONE;
        if (canHop(h)) { leapLanding = hopLanding(p, h); if (leapLanding != null) return Result.HOP; }          // already leaped once: hop freely
        if (canLeap(h)) { leapLanding = landingAfter(h, col); if (leapLanding != null) return Result.LEAP; }   // the last gap is never bridged with a plank
        if (isLastHole(h) || carried <= 0) return Result.NO_PLANK;      // a plank can never be laid on the last gap
        place(h, col);
        recheck = true;
        return Result.PLACED;
    }

    // ---------------------------------------------------------------- the leap of faith (the last gap, one plank short)
    private Point leapLanding;

    private boolean leapDone;

    /** After the leap of faith you can jump over the last gap again, in both directions, without the key scene. */
    private boolean canHop(int[] h) {
        return leapDone && isLastHole(h);
    }

    /** The tile on the other side of the last gap: straight ahead if that is floor, else the far one of the two route tiles. */
    private Point hopLanding(Player p, int[] h) {
        int c = h[0], r = h[1];
        while (c >= 0 && r >= 0 && c < cols && r < rows && hole[r][c] && !bridged[r][c]) { c += h[2]; r += h[3]; }
        if (passable(c, r)) return new Point(c, r);
        Hole last = chain.get(chain.size() - 1);
        Rectangle2D hb = p.getHitbox();
        double px = hb.getCenterX() / GameMap.TILE, py = hb.getCenterY() / GameMap.TILE;
        Point a = last.entry, b = last.exit, best = null;
        double bd = -1;
        for (Point q : new Point[] {a, b}) {
            if (q == null || !passable(q.x, q.y)) continue;
            double d = Math.hypot(q.x + 0.5 - px, q.y + 0.5 - py);
            if (d > bd) { bd = d; best = q; }
        }
        return best;
    }

    private boolean isLastHole(int[] h) {
        int id = holeId[h[1]][h[0]];
        return id >= 0 && !chain.isEmpty() && holes.get(id) == chain.get(chain.size() - 1);
    }

    /** True once every gap but the last is bridged: from now on planks are useless (GamePanel empties the inventory). */
    public boolean onlyLastGapLeft() {
        return !chain.isEmpty() && !chain.get(chain.size() - 1).crossed && crossedCount() == chain.size() - 1;
    }

    /**
     * CONTINUE at the leap checkpoint: every gap but the last gets its bridge, the loose planks are gone, and the tile just
     * before the last gap is returned (that is where the player stands).
     */
    public Point restoreBeforeLeap(CollisionMap col) {
        int t = GameMap.TILE;
        for (int i = 0; i < chain.size() - 1; i++) {
            Hole h = chain.get(i);
            for (int r = h.rect.y; r < h.rect.y + h.rect.height; r++)
                for (int c = h.rect.x; c < h.rect.x + h.rect.width; c++)
                    if (c >= 0 && r >= 0 && c < cols && r < rows && hole[r][c] && !bridged[r][c]) { bridged[r][c] = true; col.setSolid(c, r, false); }
            boolean alongX = h.rect.width >= h.rect.height;
            int len = alongX ? h.rect.width : h.rect.height;
            for (int k = 0; k < len; k += 2) {                       // one plank picture per two tiles, like the planks you lay yourself
                int n = Math.min(2, len - k);
                Rectangle area = alongX ? new Rectangle((h.rect.x + k) * t, h.rect.y * t, n * t, h.rect.height * t)
                                        : new Rectangle(h.rect.x * t, (h.rect.y + k) * t, h.rect.width * t, n * t);
                pieces.add(new Piece(area, alongX, rng.nextInt(5), rng.nextInt(5)));
            }
            h.crossed = true;
        }
        removeLoosePlanks();
        recheck = true;
        Hole last = chain.get(chain.size() - 1);
        return last.entry != null && passable(last.entry.x, last.entry.y) ? last.entry : last.exit;
    }

    /** Removes every loose plank still lying around. */
    public void removeLoosePlanks() {
        for (Pickup k : pickups) k.taken = true;
        near = null;
    }

    /** True only for the LAST gap of the route, once every other gap is bridged and exactly one plank's worth is still open. */
    private boolean canLeap(int[] h) {
        if (chain.isEmpty()) return false;
        Hole last = chain.get(chain.size() - 1);
        int id = holeId[h[1]][h[0]];
        return id >= 0 && holes.get(id) == last && !last.crossed && crossedCount() == chain.size() - 1 && planksLeft(last) == 1;
    }

    /** The first walkable tile beyond the open gap tiles in the direction (dc, dr). */
    private Point landingAfter(int[] h, CollisionMap col) {
        int c = h[0], r = h[1];
        while (c >= 0 && r >= 0 && c < cols && r < rows && hole[r][c] && !bridged[r][c]) { c += h[2]; r += h[3]; }
        if (passable(c, r) && reachesHatch(c, r)) return new Point(c, r);
        // straight ahead there is a wall (or a dead end): land where the route to the hatch continues after this gap
        Point ex = chain.get(chain.size() - 1).exit;
        return ex != null && passable(ex.x, ex.y) ? new Point(ex.x, ex.y) : null;
    }

    private boolean reachesHatch(int c, int r) {
        // [LESSON: DSA | 2D array]
        // seen stores indexed boolean data in nested arrays.
        boolean[][] seen = reach(c, r, Integer.MAX_VALUE);
        if (seen == null) return false;
        for (int y = EXIT_TILES.y; y < EXIT_TILES.y + EXIT_TILES.height; y++)
            for (int x = EXIT_TILES.x; x < EXIT_TILES.x + EXIT_TILES.width; x++) if (seen[y][x]) return true;
        return false;
    }

    /**
     * A bobbing arrow that points down at the exit hatch once only the last gap is left (screen space: call after the lighting).
     * When the hatch is off screen the arrow sits on the screen edge and points toward it.
     */
    public void drawHatchPointer(Graphics2D g, double camX, double camY, double zoom, int sw, int sh, double clock) {
        if (chain.isEmpty() || crossedCount() < chain.size() - 1) return;
        double hx = (EXIT_TILES.x + EXIT_TILES.width / 2.0) * GameMap.TILE, hy = (EXIT_TILES.y + EXIT_TILES.height / 2.0) * GameMap.TILE;
        double sx = (hx - camX) * zoom, sy = (hy - camY) * zoom;
        Object aa = g.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        AffineTransform keep = g.getTransform();
        double pulse = 0.5 + 0.5 * Math.sin(clock * 5);
        if (sx > 30 && sx < sw - 30 && sy > 60 && sy < sh - 30) {
            double bob = Math.sin(clock * 5) * 7, tipY = sy - 34 * zoom / 1.5 + bob;      // tip just above the hatch
            for (int k = 3; k >= 1; k--) {                                                 // soft glow over the hatch
                g.setColor(new Color(255, 215, 90, (int) ((10 + 14 * pulse) * (4 - k))));
                g.fillOval((int) (sx - 40 * k), (int) (sy - 22 * k), 80 * k, 44 * k);
            }
            g.translate(sx, tipY);
            fillArrow(g, 1.0);
        } else {
            double dx = sx - sw / 2.0, dy = sy - sh / 2.0, len = Math.max(1, Math.hypot(dx, dy));
            double k = Math.min((sw / 2.0 - 46) / Math.max(1e-6, Math.abs(dx)), (sh / 2.0 - 46) / Math.max(1e-6, Math.abs(dy)));
            double ex = sw / 2.0 + dx * k, ey = sh / 2.0 + dy * k;
            g.translate(ex, ey);
            g.rotate(Math.atan2(-dx, dy));                                                 // the shape points down at angle 0
            g.translate(0, Math.sin(clock * 5) * 4);
            fillArrow(g, 0.75);
        }
        g.setTransform(keep);
        if (aa != null) g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, aa);
    }

    /** An arrow whose tip is at (0,0) and points DOWN. */
    private static void fillArrow(Graphics2D g, double sc) {
        java.awt.geom.Path2D.Double p = new java.awt.geom.Path2D.Double();
        p.moveTo(0, 0);
        p.lineTo(22 * sc, -24 * sc);
        p.lineTo(9 * sc, -24 * sc);
        p.lineTo(9 * sc, -52 * sc);
        p.lineTo(-9 * sc, -52 * sc);
        p.lineTo(-9 * sc, -24 * sc);
        p.lineTo(-22 * sc, -24 * sc);
        p.closePath();
        g.setColor(new Color(0, 0, 0, 170));
        g.setStroke(new java.awt.BasicStroke(5f));
        g.draw(p);
        g.setColor(new Color(255, 214, 80));
        g.fill(p);
        g.setColor(new Color(255, 245, 190));
        g.setStroke(new java.awt.BasicStroke(1.5f));
        g.draw(p);
        g.setStroke(new java.awt.BasicStroke(1f));
    }

    /** Where the leap lands (tile), valid after interact() returned LEAP. */
    public Point leapLanding() {
        return leapLanding;
    }

    /** The leap succeeded: the last gap counts as crossed (the void itself stays solid behind the player). */
    public void completeLeap() {
        if (!chain.isEmpty()) chain.get(chain.size() - 1).crossed = true;
        leapDone = true;
        leapLanding = null;
    }

    private void place(int[] h, CollisionMap col) {
        int t = GameMap.TILE;
        List<Point> tiles = new ArrayList<>();
        tiles.add(new Point(h[0], h[1]));
        int c2 = h[0] + h[2], r2 = h[1] + h[3];
        if (c2 >= 0 && r2 >= 0 && c2 < cols && r2 < rows && hole[r2][c2] && !bridged[r2][c2]) tiles.add(new Point(c2, r2));
        int minC = Integer.MAX_VALUE, minR = Integer.MAX_VALUE, maxC = -1, maxR = -1;
        for (Point p : tiles) {
            bridged[p.y][p.x] = true;
            col.setSolid(p.x, p.y, false);                          // walkable now
            minC = Math.min(minC, p.x);
            maxC = Math.max(maxC, p.x);
            minR = Math.min(minR, p.y);
            maxR = Math.max(maxR, p.y);
        }
        Rectangle area = new Rectangle(minC * t, minR * t, (maxC - minC + 1) * t, (maxR - minR + 1) * t);
        pieces.add(new Piece(area, h[2] != 0, rng.nextInt(5), rng.nextInt(5)));
        refreshCrossed();
    }

    // ---------------------------------------------------------------- crossing the gaps, and the safety net against wasted planks
    /**
     * Walks the shortest route from the spawn to the hatch (gaps counted as walkable) and records, for each gap, the tile
     * you step from and the tile you land on. Every gap is mandatory, so the route crosses all of them.
     */
    private void computeChain() {
        // [LESSON: DSA | 2D array]
        // prev stores indexed int data in nested arrays.
        int[][] prev = new int[rows][cols];
        for (int[] row : prev) java.util.Arrays.fill(row, -2);
        ArrayDeque<int[]> q = new ArrayDeque<>();
        int[] dx = {1, -1, 0, 0}, dy = {0, 0, 1, -1};
        prev[SPAWN_TILE.y][SPAWN_TILE.x] = -1;
        q.add(new int[] {SPAWN_TILE.x, SPAWN_TILE.y});

        // [LESSON: DSA | Array]
        // goal stores indexed int data in a fixed-length array.
        int[] goal = null;
        while (!q.isEmpty() && goal == null) {
            int[] cur = q.poll();
            if (EXIT_TILES.contains(cur[0], cur[1])) { goal = cur; break; }
            for (int d = 0; d < 4; d++) {
                int nx = cur[0] + dx[d], ny = cur[1] + dy[d];
                if (nx < 0 || ny < 0 || nx >= cols || ny >= rows || baseSolid[ny][nx] || prev[ny][nx] != -2) continue;
                prev[ny][nx] = d;
                q.add(new int[] {nx, ny});
            }
        }
        if (goal == null) { System.err.println("[PlankBridge] no route from the spawn to the hatch: check SPAWN_TILE / EXIT_TILES"); return; }
        List<Point> path = new ArrayList<>();
        int x = goal[0], y = goal[1];
        while (prev[y][x] != -1) { path.add(new Point(x, y)); int d = prev[y][x]; x -= dx[d]; y -= dy[d]; }
        path.add(new Point(x, y));
        java.util.Collections.reverse(path);
        Hole open = null;
        for (int i = 1; i < path.size(); i++) {
            Point t = path.get(i);
            int id = holeId[t.y][t.x];
            if (id >= 0 && open == null) { open = holes.get(id); if (open.entry == null) open.entry = path.get(i - 1); }
            else if (id < 0 && open != null) { if (open.exit == null) { open.exit = t; chain.add(open); } open = null; }
        }
        System.out.println("[PlankBridge] route to the hatch crosses " + chain.size() + " of " + holes.size() + " gaps");
    }

    /** Open (unbridged) tiles you must still cross to get from the gap's entry to its exit, by the cheapest route. */
    private int openTiles(Hole h) {
        if (h.entry == null || h.exit == null) return 0;

        // [LESSON: DSA | 2D array]
        // dist stores indexed int data in nested arrays.
        int[][] dist = new int[rows][cols];
        for (int[] row : dist) java.util.Arrays.fill(row, Integer.MAX_VALUE);
        ArrayDeque<int[]> q = new ArrayDeque<>();
        dist[h.entry.y][h.entry.x] = 0;
        q.add(new int[] {h.entry.x, h.entry.y});
        int[] dx = {1, -1, 0, 0}, dy = {0, 0, 1, -1};
        while (!q.isEmpty()) {                                       // 0-1 breadth-first search: an open gap tile costs 1
            int[] cur = q.pollFirst();
            for (int d = 0; d < 4; d++) {
                int nx = cur[0] + dx[d], ny = cur[1] + dy[d];
                if (nx < 0 || ny < 0 || nx >= cols || ny >= rows || baseSolid[ny][nx]) continue;
                int w = hole[ny][nx] && !bridged[ny][nx] ? 1 : 0;
                int nd = dist[cur[1]][cur[0]] + w;
                if (nd >= dist[ny][nx]) continue;
                dist[ny][nx] = nd;
                if (w == 0) q.addFirst(new int[] {nx, ny}); else q.addLast(new int[] {nx, ny});
            }
        }
        return dist[h.exit.y][h.exit.x];
    }

    private void refreshCrossed() {
        for (Hole h : chain) if (!h.crossed) h.crossed = openTiles(h) == 0;
    }

    private int planksLeft(Hole h) {
        int open = openTiles(h);
        return open == Integer.MAX_VALUE ? 0 : (open + 1) / 2;
    }

    private boolean passable(int c, int r) {
        return c >= 0 && r >= 0 && c < cols && r < rows && !baseSolid[r][c] && (!hole[r][c] || bridged[r][c]);
    }

    /** Tiles the player can walk to from (sc, sr) right now (doors count as open), or null if the start is not walkable. */
    private boolean[][] reach(int sc, int sr, int maxSteps) {
        if (!passable(sc, sr)) return null;
        boolean[][] seen = new boolean[rows][cols];

        // [LESSON: DSA | 2D array]
        // dd stores indexed int data in nested arrays.
        int[][] dd = new int[rows][cols];
        ArrayDeque<int[]> q = new ArrayDeque<>();
        q.add(new int[] {sc, sr});
        seen[sr][sc] = true;
        int[] dx = {1, -1, 0, 0}, dy = {0, 0, 1, -1};
        while (!q.isEmpty()) {
            int[] cur = q.poll();
            if (dd[cur[1]][cur[0]] >= maxSteps) continue;
            for (int d = 0; d < 4; d++) {
                int nx = cur[0] + dx[d], ny = cur[1] + dy[d];
                if (!passable(nx, ny) || seen[ny][nx]) continue;
                seen[ny][nx] = true;
                dd[ny][nx] = dd[cur[1]][cur[0]] + 1;
                q.add(new int[] {nx, ny});
            }
        }
        return seen;
    }

    /**
     * After a plank was laid: if the planks the player carries plus the loose ones they can still walk to are fewer than
     * the next gap needs, drop the missing ones near the player. This can only happen after wasting planks, never otherwise.
     */
    private boolean rescueIfStuck(Player p, int carried) {
        Rectangle2D hb = p.getHitbox();
        int t = GameMap.TILE;
        int sc = (int) Math.floor(hb.getCenterX() / t), sr = (int) Math.floor(hb.getCenterY() / t);
        boolean[][] seen = reach(sc, sr, NEAR_STEPS);   // only planks within a short walk count: one you overlooked far back does not
        if (seen == null) return false;
        Hole next = null;
        for (Hole h : chain) if (!h.crossed) { next = h; break; }
        if (next == null) return false;
        int needNow = planksLeft(next);
        if (next == chain.get(chain.size() - 1)) needNow--;           // the last gap is crossed by the leap, never by a plank
        if (needNow <= 0) return false;
        int supply = carried;
        for (Pickup k : pickups) {
            if (k.taken) continue;
            int c = (int) Math.floor(k.x / t), r = (int) Math.floor(k.y / t);
            if (r >= 0 && c >= 0 && r < rows && c < cols && seen[r][c]) supply++;
        }
        int missing = needNow - supply;
        if (missing <= 0) return false;
        int placed = 0;
        for (int tier = 1; tier <= 3 && placed < missing; tier++) {   // strict spot first, then looser ones, so a spare plank always appears
            int rad = tier == 1 ? 5 : tier == 2 ? 8 : 14;
            List<Point> spots = new ArrayList<>();
            for (int r = Math.max(1, sr - rad); r <= Math.min(rows - 2, sr + rad); r++)
                for (int c = Math.max(1, sc - rad); c <= Math.min(cols - 2, sc + rad); c++) {
                    if (!seen[r][c] || hole[r][c] || bridged[r][c]) continue;
                    if (tier < 3 && (hole[r + 1][c] || hole[r - 1][c] || hole[r][c + 1] || hole[r][c - 1])) continue;
                    if (tier == 1 && (Math.max(Math.abs(c - sc), Math.abs(r - sr)) < 2
                            || baseSolid[r + 1][c] || baseSolid[r - 1][c] || baseSolid[r][c + 1] || baseSolid[r][c - 1])) continue;
                    spots.add(new Point(c, r));
                }
            java.util.Collections.shuffle(spots, rng);
            for (Point sp : spots) {
                if (placed >= missing) break;
                boolean apart = true;
                for (Pickup k : pickups) if (!k.taken && Math.hypot(k.x - (sp.x + 0.5) * t, k.y - (sp.y + 0.5) * t) < 1.5 * t) apart = false;
                if (!apart && tier < 3) continue;
                pickups.add(new Pickup(sp.x * t + t / 2.0, sp.y * t + t / 2.0, (rng.nextDouble() - 0.5) * 0.7, rng.nextInt(5)));
                placed++;
            }
        }
        return placed > 0;
    }

    // ---------------------------------------------------------------- drawing (map space; the caller already translated by the camera)
    public void draw(Graphics2D g, double clock) {
        loadSprites();
        Object oldInterp = g.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        drawHoles(g);
        drawHatch(g, clock);
        for (Piece pc : pieces) drawPiece(g, pc);
        for (Pickup k : pickups) if (!k.taken) drawPickup(g, k, k == near, clock);
        if (oldInterp != null) g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, oldInterp);
    }

    /**
     * The hatch at the end of the floor: a square opening in the ceiling above a ladder, with pale light falling through it.
     * It goes UP (into the library). Drawn in code over the EXIT_TILES, so no tiles have to be repainted in Tiled.
     */
    private void drawHatch(Graphics2D g, double clock) {
        int t = GameMap.TILE;
        int x = EXIT_TILES.x * t, y = EXIT_TILES.y * t, w = EXIT_TILES.width * t, h = EXIT_TILES.height * t;
        Rectangle clip = g.getClipBounds();
        if (clip != null && !clip.intersects(new Rectangle(x - 20, y - 20, w + 40, h + 40))) return;
        double pulse = 0.5 + 0.5 * Math.sin(clock * 2.2);
        int ox = x + 14, oy = y + 10, ow = w - 28, oh = h - 20;                       // the opening
        for (int k = 4; k >= 1; k--) {                                                  // light spilling down onto the floor around it
            g.setColor(new Color(235, 225, 190, (int) ((8 + 8 * pulse) * (5 - k))));
            g.fillRoundRect(ox - 8 * k, oy - 6 * k, ow + 16 * k, oh + 12 * k, 22, 22);
        }
        g.setColor(new Color(60, 38, 22));                                              // wooden frame
        g.fillRect(ox - 7, oy - 7, ow + 14, oh + 14);
        g.setColor(new Color(110, 78, 46));
        g.drawRect(ox - 7, oy - 7, ow + 14, oh + 14);
        g.setColor(new Color(200, 190, 160));                                           // the bright square of the ceiling opening
        g.fillRect(ox, oy, ow, oh);
        g.setColor(new Color(255, 250, 225, (int) (150 + 70 * pulse)));
        g.fillRect(ox + 6, oy + 5, ow - 12, oh - 10);
        g.setColor(new Color(120, 82, 48));                                             // ladder: two rails and rungs going up into the light
        int rail = 7, lx = ox + ow / 2 - 22, rx = ox + ow / 2 + 22 - rail;
        g.fillRect(lx, oy - 2, rail, oh + 4);
        g.fillRect(rx, oy - 2, rail, oh + 4);
        g.setColor(new Color(150, 108, 64));
        for (int i = 0; i < 5; i++) g.fillRect(lx, oy + 4 + i * (oh - 10) / 4, rx - lx + rail, 4);
        g.setColor(new Color(40, 26, 14, 150));                                         // shadow of the rails on the light
        g.fillRect(lx + 3, oy - 2, 2, oh + 4);
        g.fillRect(rx + 3, oy - 2, 2, oh + 4);
    }

    /** The gaps: a black void with splintered floorboard edges wherever it borders walkable floor. */
    private void drawHoles(Graphics2D g) {
        int t = GameMap.TILE;
        Rectangle clip = g.getClipBounds();
        for (Hole h : holes) {
            Rectangle px = new Rectangle(h.rect.x * t, h.rect.y * t, h.rect.width * t, h.rect.height * t);
            if (clip != null && !clip.intersects(px)) continue;
            for (int r = h.rect.y; r < h.rect.y + h.rect.height; r++)
                for (int c = h.rect.x; c < h.rect.x + h.rect.width; c++) {
                    if (!hole[r][c]) continue;
                    int x = c * t, y = r * t;
                    g.setColor(VOID);
                    g.fillRect(x, y, t, t);
                    if (isFloor(c, r - 1)) lip(g, c, r, 0, x, y, t);
                    if (isFloor(c, r + 1)) lip(g, c, r, 1, x, y, t);
                    if (isFloor(c - 1, r)) lip(g, c, r, 2, x, y, t);
                    if (isFloor(c + 1, r)) lip(g, c, r, 3, x, y, t);
                }
        }
    }

    private boolean isFloor(int c, int r) {
        return c >= 0 && r >= 0 && c < cols && r < rows && !baseSolid[r][c] && !hole[r][c];
    }

    /** Broken boards along one edge of a hole tile (side 0 = top, 1 = bottom, 2 = left, 3 = right), drawn inside the tile. */
    private void lip(Graphics2D g, int c, int r, int side, int x, int y, int t) {
        for (int i = 0; i < t; i += 7) {
            int hv = Math.floorMod((c * 73856093) ^ (r * 19349663) ^ (side * 83492791) ^ (i * 40503), 1000);
            int len = 3 + hv % 8, w = Math.min(7, t - i);
            g.setColor(LIP_SHADE);                                      // the dark underside just inside the edge
            int sh = len + 3;
            switch (side) {
                case 0: g.fillRect(x + i, y, w, sh); break;
                case 1: g.fillRect(x + i, y + t - sh, w, sh); break;
                case 2: g.fillRect(x, y + i, sh, w); break;
                default: g.fillRect(x + t - sh, y + i, sh, w);
            }
            g.setColor(LIP);                                             // the splintered board end
            switch (side) {
                case 0: g.fillRect(x + i, y, w - 1, len); break;
                case 1: g.fillRect(x + i, y + t - len, w - 1, len); break;
                case 2: g.fillRect(x, y + i, len, w - 1); break;
                default: g.fillRect(x + t - len, y + i, len, w - 1);
            }
        }
    }

    private void drawPiece(Graphics2D g, Piece pc) {
        Rectangle a = pc.area;
        g.setColor(new Color(0, 0, 0, 110));                        // the dark gap showing between and under the boards
        g.fillRect(a.x, a.y, a.width, a.height);

        // [LESSON: DSA | Array]
        // set stores indexed BufferedImage data in a fixed-length array.
        BufferedImage[] set = pc.horizontal ? horiz : vert;
        BufferedImage s1 = set[pc.v1], s2 = set[pc.v2];
        if (pc.horizontal) {
            int ph = a.height / 2;
            board(g, s1, a.x, a.y + 1, a.width, ph - 1);
            board(g, s2, a.x, a.y + ph, a.width, ph - 1);
        } else {
            int pw = a.width / 2;
            board(g, s1, a.x + 1, a.y, pw - 1, a.height);
            board(g, s2, a.x + pw, a.y, pw - 1, a.height);
        }
    }

    private void board(Graphics2D g, BufferedImage img, int x, int y, int w, int h) {
        if (img != null) { g.drawImage(img, x, y, w, h, null); return; }
        g.setColor(new Color(92, 66, 42));
        g.fillRect(x, y, w, h);
        g.setColor(new Color(40, 28, 18));
        g.drawRect(x, y, w, h);
    }

    private void drawPickup(Graphics2D g, Pickup k, boolean highlighted, double clock) {
        g.setColor(new Color(0, 0, 0, 80));
        g.fillOval((int) k.x - 36, (int) k.y - 5, 72, 18);          // shadow
        AffineTransform old = g.getTransform();
        g.rotate(k.angle, k.x, k.y);
        BufferedImage img = horiz[k.variant];
        if (img != null) g.drawImage(img, (int) k.x - 38, (int) k.y - 10, 76, 20, null);
        else board(g, null, (int) k.x - 38, (int) k.y - 10, 76, 20);
        if (highlighted) {
            float pulse = (float) (0.55 + 0.45 * Math.sin(clock * 5));
            g.setColor(new Color(255, 232, 140, (int) (170 * pulse)));
            g.drawRoundRect((int) k.x - 41, (int) k.y - 13, 82, 26, 8, 8);
        }
        g.setTransform(old);
    }
}
