package filecode;

import java.awt.Font;
import java.io.InputStream;

/**
 * The game's fonts, loaded once from src/assets/fonts/.
 *
 *  - ui():      New York Scary: the title, menus, HUD, prompts and dialogue. It has every letter, digit and punctuation mark
 *               EXCEPT square brackets [ ] (use parentheses instead).
 *  - whisper(): Nightscary: tall, thin horror lettering for the intro lines. The free trial version only has letters, commas
 *               and full stops; any other mark turns into a "FREE TRIAL" box, so use it for plain sentences only.
 *
 * If a file is missing the old plain fonts are used, so the game never crashes over a font.
 */
public final class GameFonts {
    // [LESSON: OOP 1 | Encapsulation]
    // Private state; related fields are managed within this class.
    private static final String UI_FILE = "/assets/fonts/NewYorkScary.ttf";
    private static final String WHISPER_FILE = "/assets/fonts/Nightscary.ttf";
    /** New York Scary is wider than the old plain fonts; sizes passed to ui() are the old sizes, stretched a little. */
    private static final float UI_SCALE = 1.15f;

    private static final Font UI = load(UI_FILE);
    private static final Font WHISPER = load(WHISPER_FILE);

    private GameFonts() {
    }

    private static Font load(String res) {
        try (InputStream in = GameFonts.class.getResourceAsStream(res)) {
            if (in != null) return Font.createFont(Font.TRUETYPE_FONT, in);
            System.err.println("[GameFonts] missing " + res + " (put the .ttf in src/assets/fonts/); using a plain font instead");
        } catch (Exception e) {
            System.err.println("[GameFonts] could not load " + res + ": " + e);
        }
        return null;
    }

    /** Main horror font at (roughly) the size the old plain font had. */
    public static Font ui(double size) {
        if (size < READABLE_BELOW) return text(size);                  // small text: plain and easy to read
        return UI != null ? UI.deriveFont((float) (size * UI_SCALE)) : new Font(Font.SERIF, Font.BOLD, (int) size);
    }

    /** Sizes under this use the clean reading font; the scary font is kept for titles, headings and big buttons. */
    private static final double READABLE_BELOW = 26;

    // [LESSON: DSA | Array]
    // READABLE stores indexed String data in a fixed-length array.
    private static final String[] READABLE = {"Georgia", "Palatino", "Times New Roman", Font.SERIF};

    /** Clean, readable bold serif for HUD, prompts, dialogue and small menu text. */
    public static Font text(double size) {
        return new Font(READABLE[0], Font.BOLD, (int) Math.round(size + 1));
    }

    /** Thin whispering font for the intro lines (falls back to ui()). */
    public static Font whisper(double size) {
        return WHISPER != null ? WHISPER.deriveFont((float) size) : ui(size);
    }
}
