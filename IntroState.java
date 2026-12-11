package filecode;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Properties;

/**
 * Remembers whether the opening cutscene has been seen. Stored in ~/.phantasm/intro.properties, a file of its own
 * (a new game erases save.properties, but the intro must stay "seen").
 */
public final class IntroState {
    // [LESSON: OOP 1 | Encapsulation]
    // Private state; related fields are managed within this class.
    private static final Path FILE = Paths.get(System.getProperty("user.home"), ".phantasm", "intro.properties");
    private static final String KEY = "hasSeenIntro";

    private IntroState() {
    }

    public static boolean hasSeenIntro() {
        if (!Files.exists(FILE)) return false;
        try (InputStream in = Files.newInputStream(FILE)) {
            Properties p = new Properties();
            p.load(in);
            return Boolean.parseBoolean(p.getProperty(KEY, "false"));
        } catch (IOException e) {
            return false;
        }
    }

    /** Called the moment the intro finishes or is skipped. */
    public static void markSeen() {
        try {
            Files.createDirectories(FILE.getParent());
            Properties p = new Properties();
            p.setProperty(KEY, "true");
            try (OutputStream out = Files.newOutputStream(FILE)) { p.store(out, "Phantasm: opening cutscene"); }
        } catch (IOException e) {
            System.err.println("[IntroState] could not save: " + e);
        }
    }

    /** Debug helper: play the intro again next time. */
    public static void reset() {
        try { Files.deleteIfExists(FILE); } catch (IOException ignored) { }
    }
}
