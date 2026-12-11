package filecode;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A fog-of-war minimap that works on every map. It shows ONLY the structure (walls and floor) of the places you have
 * already walked through and seen: nothing else (no items, doors, monsters) is ever revealed. It is zoomed in, showing
 * a small window around you, so even a fully explored map never shows up in one frame, and the map can be used to find your
 * way back through what you already know. Explored tiles are remembered per map for the whole session. M shows / hides it.
 */
public final class Minimap {
    // [LESSON: OOP 1 | Encapsulation]
    // Private state; related fields are managed within this class.
    private static final int RADIUS = 7;            // how far around you tiles get revealed (needs a clear line of sight)
    private static final int WINDOW = 18;           // tiles shown across / down: the zoom level (smaller = closer)

    /** A coloured dot for a door, cabinet or item. It only shows on tiles you have already explored. */
    public static final class Marker {
        final int col, row;
        final Color color;
        final boolean big;
        public Marker(double wx, double wy, Color color, boolean big) {
            this.col = (int) (wx / GameMap.TILE);
            this.row = (int) (wy / GameMap.TILE);
            this.color = color;
            this.big = big;
        }
    }

    // [LESSON: DSA | HashMap]
    // Hash-based key/value lookup.
    private final Map<Integer, boolean[][]> seen = new HashMap<>();
    private double timer, clock;

    public void reset() {
        seen.clear();
        timer = 0;
    }

    /** Reveals the structure around the player a few times per second. */
    public void update(double dt, int mapId, CollisionMap col, int pc, int pr) {
        clock += dt;
        timer -= dt;
        if (timer > 0 || col == null) return;
        timer = 0.2;
        int cols = col.getCols(), rows = col.getRows();

        // [LESSON: DSA | 2D array]
        // s stores indexed boolean data in nested arrays.
        boolean[][] s = seen.computeIfAbsent(mapId, k -> new boolean[cols][rows]);
        if (s.length != cols || s[0].length != rows) { s = new boolean[cols][rows]; seen.put(mapId, s); }

        // [LESSON: DSA | 2D array]
        // floor stores indexed boolean data in nested arrays.
        boolean[][] floor = new boolean[2 * RADIUS + 1][2 * RADIUS + 1];
        for (int dy = -RADIUS; dy <= RADIUS; dy++) for (int dx = -RADIUS; dx <= RADIUS; dx++) {      // floor you can actually see
            int c = pc + dx, r = pr + dy;
            if (c < 0 || r < 0 || c >= cols || r >= rows || dx * dx + dy * dy > RADIUS * RADIUS) continue;
            if (!col.isSolidTile(c, r) && (dx == 0 && dy == 0 || col.hasLineOfSight(pc, pr, c, r))) { s[c][r] = true; floor[dx + RADIUS][dy + RADIUS] = true; }
        }
        for (int dy = -RADIUS; dy <= RADIUS; dy++) for (int dx = -RADIUS; dx <= RADIUS; dx++) {      // walls that border that floor
            int c = pc + dx, r = pr + dy;
            if (c < 0 || r < 0 || c >= cols || r >= rows || !col.isSolidTile(c, r)) continue;
            for (int ny = -1; ny <= 1; ny++) for (int nx = -1; nx <= 1; nx++) {
                int fx = dx + nx + RADIUS, fy = dy + ny + RADIUS;
                if (fx >= 0 && fy >= 0 && fx < floor.length && fy < floor.length && floor[fx][fy]) { s[c][r] = true; }
            }
        }
    }

    /** Draws the zoomed window; (x, y) is its top-left corner on screen, size its width and height in pixels. */
    public void draw(Graphics2D g, int mapId, CollisionMap col, int pc, int pr, int x, int y, int size, List<Marker> marks) {
        boolean[][] s = seen.get(mapId);
        if (s == null || col == null) return;
        int cols = col.getCols(), rows = col.getRows();
        int c0 = Math.max(0, Math.min(cols - WINDOW, pc - WINDOW / 2)), r0 = Math.max(0, Math.min(rows - WINDOW, pr - WINDOW / 2));
        int cell = Math.max(2, size / WINDOW);
        int cw = Math.min(WINDOW, cols), ch = Math.min(WINDOW, rows);
        for (int j = 0; j < ch; j++) for (int i = 0; i < cw; i++) {
            int c = c0 + i, r = r0 + j;
            if (c < 0 || r < 0 || c >= cols || r >= rows || !s[c][r]) continue;
            g.setColor(col.isSolidTile(c, r) ? new Color(138, 128, 112, 225) : new Color(30, 30, 34, 215));
            g.fillRect(x + i * cell, y + j * cell, cell, cell);
        }
        if (marks != null) for (Marker m : marks) {                                            // doors, cabinets, items: only on explored tiles
            if (m.col < c0 || m.row < r0 || m.col >= c0 + cw || m.row >= r0 + ch || !s[m.col][m.row]) continue;
            int mx = x + (m.col - c0) * cell, my = y + (m.row - r0) * cell, pad = m.big ? -1 : 1;
            g.setColor(Color.BLACK);
            g.fillRect(mx + pad - 1, my + pad - 1, cell - 2 * pad + 2, cell - 2 * pad + 2);
            g.setColor(m.color);
            g.fillRect(mx + pad, my + pad, cell - 2 * pad, cell - 2 * pad);
        }
        double blink = 0.6 + 0.4 * Math.sin(clock * 6);
        g.setColor(new Color(255, 255, 255, (int) (255 * blink)));                       // you
        g.fillRect(x + (pc - c0) * cell - 1, y + (pr - r0) * cell - 1, cell + 2, cell + 2);
        g.setColor(new Color(190, 190, 190, 120));
        g.setStroke(new BasicStroke(1f));
        g.drawRect(x - 2, y - 2, cw * cell + 3, ch * cell + 3);
    }
}
