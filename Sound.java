package filecode;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Clip;
import javax.sound.sampled.FloatControl;
import javax.sound.sampled.LineEvent;

/**
 * Tiny sound-effect player. Sound.play("scream", 0.8) loads scream.wav once (kept in memory), then plays it on a
 * fresh Clip every call, so overlapping plays work and nothing blocks the game loop. Volume is 0..1.
 *
 * Looks for the file in: /assets/audio/NAME.wav, /sfx/NAME.wav (classpath), then res/sfx/NAME.wav,
 * src/assets/audio/NAME.wav, assets/audio/NAME.wav (plain file paths). Must be PCM WAV (not MP3).
 */
public final class Sound {
    // [LESSON: OOP 1 | Encapsulation]
    // Private state; related fields are managed within this class.
    // [LESSON: DSA | HashMap]
    // Hash-based key/value lookup.
    private static final Map<String, byte[]> CACHE = new HashMap<>();

    private Sound() {
    }

    /** Optional: load sounds up front so the first play never hitches. */
    public static void preload(String... names) {
        for (String n : names) load(n);
    }

    public static void play(String name, double volume) {
        // [LESSON: DSA | Array]
        // data stores indexed byte data in a fixed-length array.
        final byte[] data = load(name);
        if (data == null) return;
        final double vol = Math.max(0.0001, Math.min(1.0, volume));
        Thread t = new Thread(() -> {
            try (AudioInputStream ais = AudioSystem.getAudioInputStream(new ByteArrayInputStream(data))) {
                Clip clip = AudioSystem.getClip();
                clip.open(ais);
                if (clip.isControlSupported(FloatControl.Type.MASTER_GAIN)) {
                    FloatControl gain = (FloatControl) clip.getControl(FloatControl.Type.MASTER_GAIN);
                    float db = (float) (20.0 * Math.log10(vol));
                    gain.setValue(Math.max(gain.getMinimum(), Math.min(gain.getMaximum(), db)));
                }
                clip.addLineListener(ev -> { if (ev.getType() == LineEvent.Type.STOP) clip.close(); });
                clip.start();
            } catch (Exception e) {
                e.printStackTrace();
            }
        }, "sound-" + name);
        t.setDaemon(true);
        t.start();
    }

    private static synchronized byte[] load(String name) {
        if (CACHE.containsKey(name)) return CACHE.get(name);          // a miss is cached too (null)
        byte[] data = null;
        for (String res : new String[] {"/assets/audio/" + name + ".wav", "/sfx/" + name + ".wav"}) {
            try (InputStream in = Sound.class.getResourceAsStream(res)) {
                if (in != null) { data = readAll(in); break; }
            } catch (Exception e) { /* try the next location */ }
        }
        if (data == null) {
            for (String path : new String[] {"res/sfx/" + name + ".wav", "src/assets/audio/" + name + ".wav", "assets/audio/" + name + ".wav"}) {
                File f = new File(path);
                if (!f.exists()) continue;
                try (InputStream in = new FileInputStream(f)) { data = readAll(in); break; }
                catch (Exception e) { /* try the next location */ }
            }
        }
        if (data == null) System.err.println("[Sound] " + name + ".wav not found (put it in src/assets/audio/ or res/sfx/)");
        CACHE.put(name, data);
        return data;
    }

    private static byte[] readAll(InputStream in) throws java.io.IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        // [LESSON: DSA | Array]
        // buf stores indexed byte data in a fixed-length array.
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        return out.toByteArray();
    }
}
