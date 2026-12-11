package filecode;

import java.io.BufferedInputStream;
import java.io.InputStream;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Clip;
import javax.sound.sampled.FloatControl;

/**
 * Looping background music. Safe to call even if the sound file or the sound card is missing:
 * the game simply stays silent. Use a .wav file (e.g. src/assets/audio/ambient.wav).
 */
public final class BackGroundMusic {
    // [LESSON: OOP 1 | Encapsulation]
    // Private state; related fields are managed within this class.
    private static Clip clip;
    private static float volume = 0.6f;     // 0 = silent, 1 = full

    private BackGroundMusic() {
    }

    public static synchronized void play(String resourcePath) {
        stop();
        try (InputStream raw = BackGroundMusic.class.getResourceAsStream(resourcePath)) {
            if (raw == null) {
                System.err.println("[BackGroundMusic] File not found: " + resourcePath + " (the game will be silent)");
                return;
            }
            AudioInputStream audio = AudioSystem.getAudioInputStream(new BufferedInputStream(raw));
            clip = AudioSystem.getClip();
            clip.open(audio);
            applyVolume();
            clip.loop(Clip.LOOP_CONTINUOUSLY);
        } catch (Exception | LinkageError e) {
            System.err.println("[BackGroundMusic] Could not play " + resourcePath + ": " + e);
            clip = null;
        }
    }

    public static synchronized void stop() {
        if (clip != null) {
            clip.stop();
            clip.close();
            clip = null;
        }
    }

    public static synchronized void pause() { if (clip != null) clip.stop(); }

    public static synchronized void resume() { if (clip != null) clip.loop(Clip.LOOP_CONTINUOUSLY); }

    public static synchronized void setVolume(float v) {
        volume = Math.max(0f, Math.min(1f, v));
        applyVolume();
    }

    private static void applyVolume() {
        if (clip == null || !clip.isControlSupported(FloatControl.Type.MASTER_GAIN)) return;
        FloatControl gain = (FloatControl) clip.getControl(FloatControl.Type.MASTER_GAIN);
        float dB = volume <= 0.0001f ? gain.getMinimum() : (float) (20.0 * Math.log10(volume));
        gain.setValue(Math.max(gain.getMinimum(), Math.min(gain.getMaximum(), dB)));
    }
}
