package filecode;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Properties;

/**
 * The autosave: one tiny file (~/.phantasm/save.properties) that remembers WHICH CHARACTER you play and the LAST CHECKPOINT
 * you reached. Checkpoints are the finished floors:
 *   1 = floor 1: the silver key was found (the chase is about to start)   2 = floor 1 done (you are on floor 2)
 *   3 = floor 2: every gap but the last is bridged (the leap of faith)    4 = floor 2 done (you are in the library)
 *   5 = the library maze done.
 * GamePanel writes it by itself when a checkpoint is reached; CONTINUE reads it; START deletes it (a brand new game).
 * Every method is safe: a missing or broken file just means "no save".
 */
public final class SaveGame {
    public static final class Data {
        public final String survivor;
        public final int checkpoint;
        Data(String survivor, int checkpoint) {
            this.survivor = survivor;
            this.checkpoint = checkpoint;
        }
    }

    private SaveGame() {
    }

    private static File file() {
        File dir = new File(System.getProperty("user.home", "."), ".phantasm");
        return new File(dir, "save.properties");
    }

    public static boolean exists() {
        return read() != null;
    }

    /** The saved game, or null when there is none (or it cannot be read). */
    public static Data read() {
        File f = file();
        if (!f.isFile()) return null;
        try (InputStream in = new FileInputStream(f)) {
            Properties p = new Properties();
            p.load(in);
            String who = p.getProperty("survivor");
            int cp = Integer.parseInt(p.getProperty("checkpoint", "0").trim());
            if (who == null || cp < 1 || cp > 5) return null;
            Player.Survivor.valueOf(who);                       // throws if the name is not a real survivor
            return new Data(who, cp);
        } catch (Exception e) {
            return null;
        }
    }

    public static void write(String survivor, int checkpoint) {
        File f = file();
        try {
            f.getParentFile().mkdirs();
            Properties p = new Properties();
            p.setProperty("survivor", survivor);
            p.setProperty("checkpoint", String.valueOf(checkpoint));
            File tmp = new File(f.getParentFile(), "save.tmp");
            try (OutputStream out = new FileOutputStream(tmp)) { p.store(out, "Phantasm autosave"); }
            Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING);
            System.out.println("[Save] checkpoint " + checkpoint + " saved to " + f.getAbsolutePath());
        } catch (Exception e) {
            System.err.println("[Save] could not save: " + e);
        }
    }

    public static void delete() {
        File f = file();
        if (f.isFile() && !f.delete()) System.err.println("[Save] could not delete " + f);
    }
}
