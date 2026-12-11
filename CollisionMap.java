package filecode;

import java.awt.Point;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * The solid/free grid of one floor (a boolean[][] of 50x50 tiles) and every algorithm that works on it:
 * box collision, nearest free tile, breadth-first path finding, distance fields and Bresenham line of sight.
 */
public final class CollisionMap {
    // [LESSON: OOP 1 | Encapsulation]
    // Private state; related fields are managed within this class.
    // [LESSON: DSA | Array]
    // DX stores indexed int data in a fixed-length array.
    private static final int[] DX = {1, -1, 0, 0}, DY = {0, 0, 1, -1};

    private final int cols, rows;

    // [LESSON: DSA | 2D array]
    // solid stores indexed boolean data in nested arrays.
    private final boolean[][] solid;

    // [LESSON: DSA | 2D array]
    // doorAt stores indexed WoodenDoor data in nested arrays.
    private WoodenDoor[][] doorAt;               // door covering each tile (null = none)
    private boolean doorsSolid = true;

    public CollisionMap(int cols, int rows) {
        this.cols = cols;
        this.rows = rows;
        this.solid = new boolean[rows][cols];
    }

    public int getCols() {
        return cols;
    }
    public int getRows() {
        return rows;
    }
    public void setSolid(int c, int r, boolean value) {
        if (c >= 0 && r >= 0 && c < cols && r < rows) solid[r][c] = value;
    }

    public boolean isSolidTile(int c, int r) {
        if (c < 0 || r < 0 || c >= cols || r >= rows || solid[r][c]) return true;
        if (doorAt == null || !doorsSolid) return false;
        WoodenDoor d = doorAt[r][c];
        return d != null && d.isSolid();             // closed (or still swinging shut) doors block like walls
    }

    // [LESSON: DSA | ArrayList]
    // Resizable, ordered list.
    private List<WoodenDoor> baseDoors = new ArrayList<>();
    private final List<WoodenDoor> extraDoors = new ArrayList<>();

    /** Registers the wooden doors of this floor. Their tiles stay 0 in the Collision layer; the door decides. */
    public void setDoors(List<WoodenDoor> doors) {
        baseDoors = new ArrayList<>(doors);
        rebuildDoorGrid();
    }

    /** Adds doors GameMap doesn't know about (the iron doors). They survive a later setDoors(). */
    public void addDoors(List<? extends WoodenDoor> more) {
        extraDoors.addAll(more);
        rebuildDoorGrid();
    }

    private void rebuildDoorGrid() {
        doorAt = new WoodenDoor[rows][cols];
        for (List<WoodenDoor> group : Arrays.asList(baseDoors, extraDoors))
            for (WoodenDoor d : group) {
                int c0 = d.bounds.x / GameMap.TILE, r0 = d.bounds.y / GameMap.TILE;
                int c1 = (d.bounds.x + d.bounds.width - 1) / GameMap.TILE, r1 = (d.bounds.y + d.bounds.height - 1) / GameMap.TILE;
                for (int r = r0; r <= r1; r++)
                    for (int c = c0; c <= c1; c++)
                        if (c >= 0 && r >= 0 && c < cols && r < rows) doorAt[r][c] = d;
            }
    }

    /** false = treat every door as open (used when scattering monsters so no room counts as unreachable). */
    public void setDoorsSolid(boolean value) {
        doorsSolid = value;
    }

    public boolean isSolidPixel(double x, double y) {
        return isSolidTile((int) Math.floor(x / GameMap.TILE), (int) Math.floor(y / GameMap.TILE));
    }

    /** True if the axis-aligned box overlaps no solid tile. */
    public boolean isBoxFree(double x, double y, double w, double h) {
        int t = GameMap.TILE;
        int c0 = (int) Math.floor(x / t), c1 = (int) Math.floor((x + w - 0.001) / t);
        int r0 = (int) Math.floor(y / t), r1 = (int) Math.floor((y + h - 0.001) / t);
        for (int r = r0; r <= r1; r++)
            for (int c = c0; c <= c1; c++)
                if (isSolidTile(c, r)) return false;
        return true;
    }

    /** Nearest walkable tile to (c,r), searching outward in rings. */
    public Point nearestFree(int c, int r) {
        for (int d = 0; d < Math.max(cols, rows); d++)
            for (int dy = -d; dy <= d; dy++)
                for (int dx = -d; dx <= d; dx++)
                    if (Math.max(Math.abs(dx), Math.abs(dy)) == d && !isSolidTile(c + dx, r + dy))
                        return new Point(c + dx, r + dy);
        return new Point(1, 1);
    }

    /** Shortest 4-connected path (start and goal inclusive) or an empty list. Breadth-first search, O(tiles). */
    public List<Point> findPath(int sc, int sr, int tc, int tr) {
        return findPath(sc, sr, tc, tr, false);
    }

    /** The door covering tile (c,r), or null. */
    public WoodenDoor getDoorAt(int c, int r) {
        if (doorAt == null || c < 0 || r < 0 || c >= cols || r >= rows) return null;
        return doorAt[r][c];
    }

    /** throughDoors = true plans a route straight through closed doors (a monster will break them down). */
    private boolean blocked(int c, int r, boolean throughDoors) {
        if (!throughDoors) return isSolidTile(c, r);
        if (c < 0 || r < 0 || c >= cols || r >= rows || solid[r][c]) return true;
        WoodenDoor d = doorAt == null ? null : doorAt[r][c];
        return d != null && d.isSolid() && !d.isBreakable();     // locked iron doors can't be broken: route around them
    }

    /** Same as above but doors can be treated as passable. */
    // [LESSON: DSA | Breadth-first search (BFS)]
    // Explores a grid in FIFO order to find a shortest reachable path.
    public List<Point> findPath(int sc, int sr, int tc, int tr, boolean throughDoors) {
        List<Point> path = new ArrayList<>();
        if (blocked(tc, tr, throughDoors) || blocked(sc, sr, throughDoors)) return path;

        // [LESSON: DSA | 2D array]
        // prev stores indexed int data in nested arrays.
        int[][] prev = new int[rows][cols];
        for (int[] row : prev) Arrays.fill(row, -2);

        // [LESSON: DSA | ArrayDeque]
        // FIFO queue of grid coordinates for breadth-first exploration.
        ArrayDeque<int[]> q = new ArrayDeque<>();
        q.add(new int[] {sc, sr});
        prev[sr][sc] = -1;
        while (!q.isEmpty()) {
            // [LESSON: DSA | Array]
            // cur stores indexed int data in a fixed-length array.
            int[] cur = q.poll();
            if (cur[0] == tc && cur[1] == tr) break;
            for (int d = 0; d < 4; d++) {
                int nx = cur[0] + DX[d], ny = cur[1] + DY[d];
                if (blocked(nx, ny, throughDoors) || prev[ny][nx] != -2) continue;
                prev[ny][nx] = d;
                q.add(new int[] {nx, ny});
            }
        }
        if (prev[tr][tc] == -2) return path;
        int x = tc, y = tr;
        while (!(x == sc && y == sr)) {
            path.add(new Point(x, y));
            int d = prev[y][x];
            x -= DX[d];
            y -= DY[d];
        }
        path.add(new Point(sc, sr));
        Collections.reverse(path);
        return path;
    }

    /** Walking distance (in tiles) from (sc,sr) to every reachable tile; -1 where unreachable. */
    // [LESSON: DSA | Breadth-first search (BFS)]
    // Computes shortest tile distances from a starting tile.
    public int[][] distanceField(int sc, int sr) {
        // [LESSON: DSA | 2D array]
        // dist stores indexed int data in nested arrays.
        int[][] dist = new int[rows][cols];
        for (int[] row : dist) Arrays.fill(row, -1);
        if (isSolidTile(sc, sr)) return dist;
        ArrayDeque<int[]> q = new ArrayDeque<>();
        dist[sr][sc] = 0;
        q.add(new int[] {sc, sr});
        while (!q.isEmpty()) {
            int[] cur = q.poll();
            for (int d = 0; d < 4; d++) {
                int nx = cur[0] + DX[d], ny = cur[1] + DY[d];
                if (isSolidTile(nx, ny) || dist[ny][nx] != -1) continue;
                dist[ny][nx] = dist[cur[1]][cur[0]] + 1;
                q.add(new int[] {nx, ny});
            }
        }
        return dist;
    }

    /** Bresenham line of sight between two tiles: false if any solid tile lies between them. */
    public boolean hasLineOfSight(int x0, int y0, int x1, int y1) {
        int dx = Math.abs(x1 - x0), dy = Math.abs(y1 - y0);
        int sx = x0 < x1 ? 1 : -1, sy = y0 < y1 ? 1 : -1;
        int err = dx - dy;
        while (true) {
            if (isSolidTile(x0, y0)) return false;
            if (x0 == x1 && y0 == y1) return true;
            int e2 = 2 * err;
            if (e2 > -dy) { err -= dy; x0 += sx; }
            if (e2 < dx)  { err += dx; y0 += sy; }
        }
    }
}
