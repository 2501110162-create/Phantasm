package filecode;

import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import java.io.BufferedInputStream;
import java.io.File;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/**
 * Global interaction lock (debounce) for every interactive object on every map.
 *  - a short global debounce after any interaction (no double-fires from one key press),
 *  - an object stays locked while the sound effect / music it started is still playing,
 *  - an object that spoke stays locked until the dialogue is finished, and while ANY dialogue is on screen
 *    "speaking" objects (music box, radio, satchel, books, vault...) cannot be triggered, so text never overlaps.
 * A locked object shows no prompt and ignores E.
 */
final class InteractionGate {
    // [LESSON: OOP 1 | Encapsulation]
    // Private state; related fields are managed within this class.
    private static final double DEBOUNCE = 0.30;
    private double now;
    private double debounceUntil;

    // [LESSON: DSA | HashMap]
    // Hash-based key/value lookup.
    private final Map<String, Double> lockedUntil = new HashMap<>();
    private final Map<String, Boolean> speakers = new HashMap<>();   // objects that started the dialogue that is still on screen
    private boolean dialogueActive;
    private static final Map<String, Double> LEN = new HashMap<>();

    /** Call every frame with the dialogue state. */
    void tick(double dt, boolean dialogueOn) {
        now += dt;
        dialogueActive = dialogueOn;
        if (!dialogueOn && !speakers.isEmpty()) speakers.clear();
        if (lockedUntil.size() > 64) lockedUntil.values().removeIf(t -> t <= now);
    }

    /** speaks = the object talks / opens text, so it also waits for any dialogue on screen. key == null: nothing to lock. */
    boolean ready(String key, boolean speaks) {
        if (key == null) return true;
        if (now < debounceUntil) return false;
        Double t = lockedUntil.get(key);
        if (t != null && now < t) return false;
        if (speakers.containsKey(key)) return false;
        return !(speaks && dialogueActive);
    }

    /** Like ready() but ignores the short debounce, so a prompt does not flicker after each use. */
    boolean promptReady(String key, boolean speaks) {
        if (key == null) return true;
        Double t = lockedUntil.get(key);
        if (t != null && now < t) return false;
        if (speakers.containsKey(key)) return false;
        return !(speaks && dialogueActive);
    }

    /** Register a successful interaction: audioSeconds of sound (0 = none) and whether it started dialogue. */
    void used(String key, double audioSeconds, boolean startedDialogue) {
        debounceUntil = now + DEBOUNCE;
        if (key == null) return;
        if (audioSeconds > 0) lockedUntil.put(key, now + audioSeconds);
        if (startedDialogue) speakers.put(key, Boolean.TRUE);
    }

    /** Length of /assets/audio/NAME.wav in seconds (cached; 0 if unknown). */
    static double seconds(String name, double cap) {
        if (name == null) return 0;
        Double d = LEN.get(name);
        if (d == null) {
            d = 0.0;
            for (String path : new String[] {"/assets/audio/" + name + ".wav"}) {
                try (InputStream in = InteractionGate.class.getResourceAsStream(path)) {
                    if (in == null) continue;
                    try (AudioInputStream ais = AudioSystem.getAudioInputStream(new BufferedInputStream(in))) {
                        d = ais.getFrameLength() / (double) ais.getFormat().getFrameRate();
                    }
                    break;
                } catch (Exception ignored) { }
            }
            if (d == 0.0) {
                File f = new File("src/assets/audio/" + name + ".wav");
                if (f.exists()) {
                    try (AudioInputStream ais = AudioSystem.getAudioInputStream(f)) {
                        d = ais.getFrameLength() / (double) ais.getFormat().getFrameRate();
                    } catch (Exception ignored) { }
                }
            }
            LEN.put(name, d);
        }
        return cap > 0 ? Math.min(cap, d) : d;
    }
}
