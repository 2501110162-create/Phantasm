package filecode;

import java.awt.AlphaComposite;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import javax.imageio.ImageIO;

/**
 * Drifting smoke for the title menu and the pause menu. The smoke video is a sprite sheet (src/assets/ui/smoke_sheet.jpg:
 * 169 frames of 256x144 in a 17 x 10 grid, 10 frames per second). Frames play forward and then backward ("ping-pong"), so
 * the loop never has a visible seam. The brightness of each pixel becomes its opacity, so it drifts OVER the artwork like
 * real smoke. It keeps its own clock, so it needs no update() call: just draw(g, w, h, strength) in the menu's paint code.
 */
public final class SmokeOverlay {
    // [LESSON: OOP 1 | Encapsulation]
    // Private state; related fields are managed within this class.
    private static final int FW = 256, FH = 144, COLS = 17, FRAMES = 169;
    private static final double FPS = 10.0;

    // [LESSON: DSA | Array]
    // frames stores indexed BufferedImage data in a fixed-length array.
    private static BufferedImage[] frames;
    private static boolean tried;
    private static final long START = System.nanoTime();

    private SmokeOverlay() {
    }

    private static synchronized BufferedImage[] load() {
        if (tried) return frames;
        tried = true;
        for (String path : new String[] {"/assets/ui/smoke_sheet.jpg", "/assets/smoke_sheet.jpg", "/smoke_sheet.jpg"}) {
            try (InputStream in = SmokeOverlay.class.getResourceAsStream(path)) {
                if (in == null) continue;
                BufferedImage sheet = ImageIO.read(in);

                // [LESSON: DSA | Array]
                // f stores indexed BufferedImage data in a fixed-length array.
                BufferedImage[] f = new BufferedImage[FRAMES];

                // [LESSON: DSA | Array]
                // px stores indexed int data in a fixed-length array.
                int[] px = new int[FW * FH];
                for (int i = 0; i < FRAMES; i++) {
                    sheet.getRGB((i % COLS) * FW, (i / COLS) * FH, FW, FH, px, 0, FW);
                    for (int k = 0; k < px.length; k++) {
                        int lum = px[k] & 0xFF;                                      // grey level -> opacity of a pale grey-white
                        int a = Math.min(255, lum * 2 / 3 + (lum > 40 ? 10 : 0));
                        px[k] = (a << 24) | (214 << 16) | (220 << 8) | 218;
                    }
                    f[i] = new BufferedImage(FW, FH, BufferedImage.TYPE_INT_ARGB);
                    f[i].setRGB(0, 0, FW, FH, px, 0, FW);
                }
                frames = f;
                return frames;
            } catch (Exception e) { /* try the next folder */ }
        }
        System.err.println("[SmokeOverlay] smoke_sheet.jpg not found (put it in src/assets/ui/): no smoke");
        return null;
    }

    /** Draws the smoke over (0,0)-(w,h). strength 0..1 (about 0.5 looks right on the menus). */
    public static void draw(Graphics2D g, int w, int h, float strength) {
        BufferedImage[] f = load();
        if (f == null || strength <= 0) return;
        double t = (System.nanoTime() - START) / 1e9 * FPS;
        int period = 2 * (FRAMES - 1);                                              // forward, then backward
        int i = (int) (t % period);
        if (i >= FRAMES) i = period - i;
        java.awt.Composite old = g.getComposite();
        Object interp = g.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, Math.min(1f, strength)));
        g.drawImage(f[i], 0, 0, w, h, null);
        g.setComposite(old);
        if (interp != null) g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, interp);
    }
}
