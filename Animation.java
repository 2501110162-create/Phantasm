package filecode;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;

/**
 * A sequence of frames with its own clock, plus the loader that slices rows out of the character
 * atlases (assets/sprites/boy.png and girl.png). Atlas layout: 5 columns x 24 rows;
 * row = action * 4 + atlasDirection (0 = front, 1 = back, 2 = side facing left, 3 = extra side).
 *
 * The rows in these sheets are NOT on a perfect grid (some rows are taller or shifted), so each
 * row's real vertical extent is detected from the transparent gaps between rows. That keeps heads
 * and feet intact. If detection fails, a uniform grid is used instead.
 */
public final class Animation {
    public static final int CELL_W = 96, CELL_H = 96;   // size of the placeholder box

    // [LESSON: OOP 1 | Encapsulation]
    // Private state; related fields are managed within this class.
    private static final int ROWS = 24, COLS = 5;

    // [LESSON: DSA | HashMap]
    // Hash-based key/value lookup.
    private static final Map<String, BufferedImage> ATLASES = new HashMap<>();
    private static final Map<String, int[][]> BANDS = new HashMap<>();

    // [LESSON: DSA | Array]
    // frames stores indexed BufferedImage data in a fixed-length array.
    private final BufferedImage[] frames;
    private final double frameTime;
    private final boolean loop;
    private double clock;

    public Animation(BufferedImage[] frames, double frameTime, boolean loop) {
        this.frames = frames;
        this.frameTime = frameTime;
        this.loop = loop;
    }

    public void update(double dt) {
        clock += dt;
    }
    public void reset() {
        clock = 0;
    }

    public int frameIndex() {
        int i = (int) (clock / frameTime);
        return loop ? i % frames.length : Math.min(i, frames.length - 1);
    }

    public BufferedImage frame() {
        return frames[frameIndex()];
    }
    public boolean isFinished() {
        return !loop && clock >= frameTime * frames.length;
    }

    /** Cuts `count` frames out of one atlas row, optionally mirrored (used for facing right). */
    public static synchronized BufferedImage[] sliceRow(String atlasPath, int row, int count, boolean flip) {
        BufferedImage atlas = ATLASES.computeIfAbsent(atlasPath, Animation::readAtlas);

        // [LESSON: DSA | 2D array]
        // bands stores indexed int data in nested arrays.
        int[][] bands = atlas != null ? bandsFor(atlasPath, atlas) : null;

        // [LESSON: DSA | Array]
        // out stores indexed BufferedImage data in a fixed-length array.
        BufferedImage[] out = new BufferedImage[count];
        for (int i = 0; i < count; i++) {
            BufferedImage sub = atlas != null ? cut(atlas, bands, row, i) : null;
            if (sub != null) {
                out[i] = flip ? mirror(sub) : sub;
            } else {
                System.err.println("[Animation] bad cell " + atlasPath + " row=" + row + " col=" + i
                        + " atlas=" + (atlas == null ? "null" : atlas.getWidth() + "x" + atlas.getHeight()));
                out[i] = placeholder();
            }
        }
        return out;
    }

    /** Same as above, not mirrored. A grey placeholder is used if the PNG is missing. */
    public static BufferedImage[] sliceRow(String atlasPath, int row, int count) {
        return sliceRow(atlasPath, row, count, false);
    }

    private static BufferedImage cut(BufferedImage atlas, int[][] bands, int row, int col) {
        int aw = atlas.getWidth(), ah = atlas.getHeight();
        if (row < 0 || row >= ROWS || col < 0 || col >= COLS) return null;
        int x0 = (int) Math.round(col * aw / (double) COLS);
        int x1 = (int) Math.round((col + 1) * aw / (double) COLS);
        int y0, y1;
        if (bands != null) {
            y0 = bands[row][0];
            y1 = bands[row][1] + 1;
        } else {
            y0 = (int) Math.round(row * ah / (double) ROWS);
            y1 = (int) Math.round((row + 1) * ah / (double) ROWS);
        }
        if (x1 > aw || y1 > ah || x1 <= x0 || y1 <= y0) return null;
        return atlas.getSubimage(x0, y0, x1 - x0, y1 - y0);
    }

    /** Finds the top/bottom pixel row of each of the 24 sprite rows (null if it can't find exactly 24). */
    private static int[][] bandsFor(String path, BufferedImage atlas) {
        if (BANDS.containsKey(path)) return BANDS.get(path);
        int w = atlas.getWidth(), h = atlas.getHeight();

        // [LESSON: DSA | Array]
        // ink stores indexed boolean data in a fixed-length array.
        boolean[] ink = new boolean[h];
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++)
                if (((atlas.getRGB(x, y) >>> 24) & 0xFF) > 10) { ink[y] = true; break; }

        // [LESSON: DSA | ArrayList]
        // Resizable, ordered list.
        List<int[]> found = new ArrayList<>();
        int y = 0;
        while (y < h) {
            if (!ink[y]) { y++; continue; }
            int start = y;
            while (y < h && ink[y]) y++;
            int end = y - 1;

            // [LESSON: DSA | Array]
            // last stores indexed int data in a fixed-length array.
            int[] last = found.isEmpty() ? null : found.get(found.size() - 1);
            if (last != null && start - last[1] <= 3) last[1] = end;   // stray pixel row just under a sprite
            else found.add(new int[] { start, end });
        }
        found.removeIf(b -> b[1] - b[0] < 5);   // ignore specks

        // [LESSON: DSA | 2D array]
        // result stores indexed int data in nested arrays.
        int[][] result = null;
        if (found.size() == ROWS) result = found.toArray(new int[0][]);
        else System.err.println("[Animation] " + path + ": found " + found.size() + " sprite rows, expected "
                + ROWS + " - using a uniform grid instead");
        BANDS.put(path, result);
        return result;
    }

    private static BufferedImage mirror(BufferedImage src) {
        BufferedImage img = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.drawImage(src, src.getWidth(), 0, -src.getWidth(), src.getHeight(), null);
        g.dispose();
        return img;
    }

    private static BufferedImage readAtlas(String path) {
        try (InputStream in = Animation.class.getResourceAsStream(path)) {
            if (in != null) return cleanOutline(ImageIO.read(in));
            System.err.println("[Animation] Missing sprite atlas " + path + " (put it in src/assets/sprites/)");
        } catch (IOException e) {
            e.printStackTrace();
        }
        return null;
    }

    /**
     * boy.png has a thin light-grey/white fringe around the character. This darkens any light, greyish
     * pixel that touches transparency so it matches the dark outline the girl sheet already has.
     */
    private static BufferedImage cleanOutline(BufferedImage src) {
        if (src == null) return null;
        int w = src.getWidth(), h = src.getHeight();
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.drawImage(src, 0, 0, null);
        g.dispose();

        // [LESSON: DSA | Array]
        // px stores indexed int data in a fixed-length array.
        int[] px = img.getRGB(0, 0, w, h, null, 0, w);

        // [LESSON: DSA | Array]
        // out stores indexed int data in a fixed-length array.
        int[] out = px.clone();
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++) {
                int p = px[y * w + x];
                int a = p >>> 24;
                if (a <= 10) { out[y * w + x] = 0x00121216; continue; }   // transparent: dark RGB, so no white bleeds in when scaled
                boolean edge = x == 0 || y == 0 || x == w - 1 || y == h - 1
                        || (px[y * w + x - 1] >>> 24) <= 10 || (px[y * w + x + 1] >>> 24) <= 10
                        || (px[(y - 1) * w + x] >>> 24) <= 10 || (px[(y + 1) * w + x] >>> 24) <= 10;
                if (!edge) continue;
                int r = (p >> 16) & 0xFF, gr = (p >> 8) & 0xFF, b = p & 0xFF;
                int lum = (r + gr + b) / 3;
                boolean greyish = Math.max(r, Math.max(gr, b)) - Math.min(r, Math.min(gr, b)) < 30;
                if (lum > 110 && greyish) out[y * w + x] = (Math.max(a, 160) << 24) | (18 << 16) | (18 << 8) | 22;
            }
        img.setRGB(0, 0, w, h, out, 0, w);
        return img;
    }

    private static BufferedImage placeholder() {
        BufferedImage img = new BufferedImage(CELL_W, CELL_H, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setColor(new Color(120, 120, 140));
        g.fillRoundRect(30, 14, 36, 70, 12, 12);
        g.dispose();
        return img;
    }
}
