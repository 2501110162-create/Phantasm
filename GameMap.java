package filecode;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Abstract base class of every floor (Floor001, Floor002, Basement003).
 * A map is a stack of 2D int[][] tile layers (row-major, value = Tiled gid, 0 = empty), a CollisionMap
 * built from them, plus the portals, lamps and monsters of that floor.
 *
 * POLYMORPHISM: each subclass only says WHICH .tmj it uses and what lives on the floor
 * (portals, lights, monster count); loading and drawing are shared here.
 */
// [LESSON: OOP 4 | Abstraction]
// Defines a shared base type; concrete subclasses supply required behavior.
public abstract class GameMap {
    public static final int TILE = 50;                 // Phantasm uses 50x50 pixel tiles

    // [LESSON: OOP 1 | Encapsulation]
    // Private state; related fields are managed within this class.
    private static final int GID_MASK = 0x1FFFFFFF;    // strips Tiled flip flags

    protected static final Color AMBER = new Color(255, 170, 80), RED = new Color(255, 60, 40),
            CYAN = new Color(110, 200, 255), GREEN = new Color(90, 255, 140), TEAL = new Color(80, 220, 200);

    // ------------------------------------------------------------------ nested data holders
    static final class Layer {
        final String name;

        // [LESSON: DSA | 2D array]
        // gid stores indexed int data in nested arrays.
        final int[][] gid;
        final boolean visible;
        Layer(String name, int[][] gid, boolean visible) {
            this.name = name;
            this.gid = gid;
            this.visible = visible;
        }
    }

    /** A tile atlas image plus the Tiled gid range it covers (tiles authored at another size are scaled to 50px). */
    static final class TileSet {
        private final int firstGid, tileW, tileH, columns, tileCount;
        private final BufferedImage image;

        // [LESSON: DSA | HashMap]
        // Hash-based key/value lookup.
        private final java.util.Map<Integer, BufferedImage> cache = new java.util.HashMap<>();

        TileSet(int firstGid, BufferedImage image, int tileW, int tileH, int columns, int tileCount) {
            this.firstGid = firstGid;
            this.image = image;
            this.tileW = tileW;
            this.tileH = tileH;
            this.columns = Math.max(1, columns);
            this.tileCount = tileCount;
        }

        BufferedImage get(int gid) {
            if (image == null || gid < firstGid || gid >= firstGid + tileCount) return null;
            return cache.computeIfAbsent(gid - firstGid, local -> {
                int cx = (local % columns) * tileW, cy = (local / columns) * tileH;
                if (cx + tileW > image.getWidth() || cy + tileH > image.getHeight()) return null;
                BufferedImage sub = image.getSubimage(cx, cy, tileW, tileH);
                if (tileW == TILE && tileH == TILE) return sub;
                BufferedImage scaled = new BufferedImage(TILE, TILE, BufferedImage.TYPE_INT_ARGB);
                Graphics2D g = scaled.createGraphics();
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.drawImage(sub, 0, 0, TILE, TILE, null);
                g.dispose();
                return scaled;
            });
        }
    }

    // ------------------------------------------------------------------ state
    private final int id;
    private int cols, rows;

    // [LESSON: DSA | ArrayList]
    // Resizable, ordered list.
    private final List<Layer> layers = new ArrayList<>();
    private final List<TileSet> tilesets = new ArrayList<>();
    private CollisionMap collision;
    private Point tiledSpawn;
    private final List<Portal> portals = new ArrayList<>();
    private final List<Lighting.Light> lights = new ArrayList<>();
    private final List<Monster> monsters = new ArrayList<>();
    private final List<WoodenDoor> doors = new ArrayList<>();

    protected GameMap(int id) {
        this.id = id;
    }

    // ------------------------------------------------------------------ what each floor must define
    // [LESSON: OOP 4 | Abstraction]
    // Defines required subclass behavior.
    public abstract String getName();

    /** File name without extension, e.g. "Floor001" -> assets/maps/Floor001.tmj */
    public abstract String getTmjName();

    protected abstract void definePortals(List<Portal> out);

    protected abstract void defineLights(List<Lighting.Light> out);

    protected abstract int getMonsterCount();

    /** Used when the .tmj has no PLAYER_SPAWN object. The nearest walkable tile is used. */
    protected abstract Point getDefaultSpawnTile();

    // ------------------------------------------------------------------ loading (template method)
    /** Reads the .tmj, builds collision, then asks the subclass for its portals, lights and monster count. */
    // [LESSON: OOP 4 | Abstraction]
    // Template method hides map loading steps and delegates floor-specific details to subclasses.
    public final void load(Random rnd) {
        WoodenDoor.ensureSprites();
        MapLoader.load(this);
        buildCollision();
        collision.setDoors(doors);
        definePortals(portals);
        defineLights(lights);
        collision.setDoorsSolid(false);              // spawn as if every door were open

        // [LESSON: OOP 3 | Polymorphism]
        // Calls the actual floor subclass to determine its monster count.
        populateMonsters(getMonsterCount(), rnd);
        collision.setDoorsSolid(true);
    }

    // ---- called by MapLoader ----
    void initGrid(int cols, int rows) {
        this.cols = cols;
        this.rows = rows;
    }
    void addLayer(String name, int[][] gid, boolean visible) {
        layers.add(new Layer(name, gid, visible));
    }
    void addTileSet(TileSet ts) {
        tilesets.add(ts);
    }
    void setTiledSpawn(Point p) {
        tiledSpawn = p;
    }
    void addDoor(WoodenDoor d) {
        doors.add(d);
    }

    /** Collision = the "Collision" layer if present, otherwise every wall/furniture-like layer. */
    private void buildCollision() {
        collision = new CollisionMap(cols, rows);
        Layer explicit = null;
        for (Layer l : layers) if (l.name.equalsIgnoreCase("collision")) explicit = l;
        for (Layer l : layers) {
            String n = l.name.toLowerCase();
            boolean use = explicit != null ? l == explicit
                    : n.contains("wall") || n.contains("furn") || n.contains("obstacle") || n.contains("block") || n.contains("object");
            if (!use) continue;
            for (int r = 0; r < rows; r++)
                for (int c = 0; c < cols; c++)
                    if (l.gid[r][c] != 0) collision.setSolid(c, r, true);
        }
    }

    /** Places n crawlers on walkable tiles at least 12 steps (BFS distance) from the arrival tile. */
    private void populateMonsters(int n, Random rnd) {
        Point a = getArrival();

        // [LESSON: DSA | 2D array]
        // dist stores indexed int data in nested arrays.
        int[][] dist = collision.distanceField(a.x, a.y);
        List<Point> candidates = new ArrayList<>();
        for (int r = 0; r < rows; r++)
            for (int c = 0; c < cols; c++)
                if (dist[r][c] >= 12) candidates.add(new Point(c, r));
        for (int i = 0; i < n && !candidates.isEmpty(); i++) {
            Point p = candidates.remove(rnd.nextInt(candidates.size()));
            monsters.add(new Monster.Crawler(p.x * TILE + TILE / 2.0, p.y * TILE + TILE - 6, rnd.nextLong()));
        }
    }

    /** A handful of dim, flickering lamps on random walkable tiles; everything else stays black. */
    protected final void scatterLights(List<Lighting.Light> out, int count, long seed) {
        Random rnd = new Random(seed);

        // [LESSON: DSA | Array]
        // palette stores indexed Color data in a fixed-length array.
        Color[] palette = {AMBER, AMBER, RED, CYAN};
        for (int i = 0, guard = 0; i < count && guard < 2000; guard++) {
            int c = 1 + rnd.nextInt(Math.max(1, cols - 2)), r = 1 + rnd.nextInt(Math.max(1, rows - 2));
            if (collision.isSolidTile(c, r)) continue;
            out.add(new Lighting.Light((c + 0.5) * TILE, (r + 0.5) * TILE, 190 + rnd.nextInt(70), palette[rnd.nextInt(palette.length)], 0.35));
            i++;
        }
    }

    // ------------------------------------------------------------------ queries
    public int getId() {
        return id;
    }
    public int getCols() {
        return cols;
    }
    public int getRows() {
        return rows;
    }
    public int getPixelWidth() {
        return cols * TILE;
    }
    public int getPixelHeight() {
        return rows * TILE;
    }
    public CollisionMap getCollision() {
        return collision;
    }
    public List<Portal> getPortals() {
        return portals;
    }
    public List<Lighting.Light> getLights() {
        return lights;
    }
    public List<Monster> getMonsters() {
        return monsters;
    }
    public List<WoodenDoor> getDoors() {
        return doors;
    }

    // ------------------------------------------------------------------ wooden doors
    public void updateDoors(double dt) {
        for (WoodenDoor d : doors) d.update(dt);
    }

    private WoodenDoor doorNear(Rectangle2D hitbox, int reach) {
        WoodenDoor best = null;
        double bestDist = Double.MAX_VALUE;
        for (WoodenDoor d : doors) {
            if (!d.inReach(hitbox, reach)) continue;
            double dist = Math.hypot(d.bounds.getCenterX() - hitbox.getCenterX(), d.bounds.getCenterY() - hitbox.getCenterY());
            if (dist < bestDist) { bestDist = dist; best = d; }
        }
        return best;
    }

    /** E key: opens/closes the nearest door in reach. Returns true if one changed. */
    public boolean interactDoor(Rectangle2D hitbox, int reach) {
        WoodenDoor d = doorNear(hitbox, reach);
        return d != null && d.tryToggle(hitbox, reach);
    }

    /** HUD text like "Open door" / "Close door", or null when no door is in reach. */
    public String doorPrompt(Rectangle2D hitbox, int reach) {
        WoodenDoor d = doorNear(hitbox, reach);
        if (d == null) return null;
        if (d.isOpen() && d.bounds.intersects(hitbox)) return null;     // standing in the doorway
        return d.isOpen() ? "Close door" : "Open door";
    }

    /** Walkable arrival tile: the map's PLAYER_SPAWN object, or the subclass default, moved to the nearest free tile. */
    public Point getArrival() {
        Point s = tiledSpawn != null ? tiledSpawn : getDefaultSpawnTile();
        return collision.nearestFree(s.x, s.y);
    }

    public Portal portalAt(Rectangle2D hitbox) {
        for (Portal p : portals) if (p.touches(hitbox)) return p;
        return null;
    }

    // ------------------------------------------------------------------ rendering
    private BufferedImage tileImage(int gid) {
        for (TileSet ts : tilesets) {
            BufferedImage img = ts.get(gid);
            if (img != null) return img;
        }
        return null;
    }

    /** Draws every visible tile layer, but only the tiles that are on screen. */
    public void render(Graphics2D g, int camX, int camY, int viewW, int viewH) {
        int c0 = Math.max(0, camX / TILE), c1 = Math.min(cols - 1, (camX + viewW) / TILE);
        int r0 = Math.max(0, camY / TILE), r1 = Math.min(rows - 1, (camY + viewH) / TILE);
        for (Layer l : layers) {
            if (!l.visible) continue;
            for (int r = r0; r <= r1; r++) {
                for (int c = c0; c <= c1; c++) {
                    int gid = l.gid[r][c] & GID_MASK;
                    if (gid == 0) continue;
                    BufferedImage img = tileImage(gid);
                    if (img != null) {
                        g.drawImage(img, c * TILE, r * TILE, null);
                    } else {                               // magenta = a tile whose image could not be found
                        g.setColor(new Color(150, 40, 150));
                        g.fillRect(c * TILE, r * TILE, TILE, TILE);
                    }
                }
            }
        }
        renderDoors(g, camX, camY, viewW, viewH);
    }

    /** Draws the animated doors (call in map space, after the tile layers and before the entities). */
    private void renderDoors(Graphics2D g, int camX, int camY, int viewW, int viewH) {
        for (WoodenDoor d : doors) {
            if (d.bounds.x + d.bounds.width + TILE < camX || d.bounds.x - TILE > camX + viewW
                    || d.bounds.y + d.bounds.height + TILE < camY || d.bounds.y - TILE > camY + viewH) continue;
            d.draw(g, 0, 0);                               // g is already translated by the camera
        }
    }

    /** Debug overlay: red = solid tiles, cyan = portals. */
    public void renderDebug(Graphics2D g, int camX, int camY, int viewW, int viewH) {
        int c0 = Math.max(0, camX / TILE), c1 = Math.min(cols - 1, (camX + viewW) / TILE);
        int r0 = Math.max(0, camY / TILE), r1 = Math.min(rows - 1, (camY + viewH) / TILE);
        g.setColor(new Color(255, 0, 0, 70));
        for (int r = r0; r <= r1; r++)
            for (int c = c0; c <= c1; c++)
                if (collision.isSolidTile(c, r)) g.fillRect(c * TILE, r * TILE, TILE, TILE);
        g.setColor(new Color(80, 200, 255, 120));
        for (Portal p : portals)
            g.fillRect(p.getZone().x * TILE, p.getZone().y * TILE, p.getZone().width * TILE, p.getZone().height * TILE);
    }
}
