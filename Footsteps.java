package filecode;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Clip;
import javax.sound.sampled.FloatControl;

/**
 * Walking and running sounds for every floor: a looping clip that plays while the player really moves (it compares the
 * position from one frame to the next, so pushing against a wall is silent) and stops at once when they stand still.
 * Files: footstep_walk.wav and footstep_run.wav in src/assets/audio/ (PCM WAV). Crouch-walking is the walk loop, quieter.
 */
public final class Footsteps {
    // [LESSON: OOP 1 | Encapsulation]
    // Private state; related fields are managed within this class.
    private static final double WALK_VOL = 0.55, RUN_VOL = 0.7, CROUCH_VOL = 0.25;
    private static final double MOVING_PX_PER_SEC = 25;        // slower than this counts as standing still

    private Clip walk, run, playing;
    private boolean loaded;
    private double lastX, lastY;
    private boolean haveLast;
    private double smooth, stillT, prevDt;

    /** Call every frame while the game is running. */
    public void update(double dt, double x, double y, boolean running, boolean crouching, boolean alive) {
        if (!loaded) { loaded = true; walk = open("footstep_walk"); run = open("footstep_run"); }
        // the position changed during the PREVIOUS update, so divide by that update's length, not this one's
        double speed = haveLast && prevDt > 0 ? Math.hypot(x - lastX, y - lastY) / prevDt : 0;
        prevDt = dt;
        lastX = x;
        lastY = y;
        haveLast = true;
        boolean teleport = speed >= 2000;                                          // a huge jump = a teleport (new floor), not a step
        if (teleport) { smooth = 0; stillT = 1; }
        else smooth += (speed - smooth) * Math.min(1, dt * 14);                    // smoothed: frame-to-frame jitter no longer cuts the sound
        boolean wasPlaying = playing != null;
        boolean moving = alive && !teleport && smooth >= (wasPlaying ? MOVING_PX_PER_SEC * 0.5 : MOVING_PX_PER_SEC);   // hysteresis
        if (moving) stillT = 0; else stillT += dt;
        if (!moving) { if (stillT > 0.12 || !alive || teleport) stop(); return; }  // stops only after a real pause, not one slow frame
        Clip want = running && !crouching ? run : walk;
        if (want == null) return;
        setVolume(want, crouching ? CROUCH_VOL : running ? RUN_VOL : WALK_VOL);
        if (want != playing) {
            stop();
            want.setFramePosition(0);
            want.loop(Clip.LOOP_CONTINUOUSLY);
            playing = want;
        }
    }

    /** Silence (pause, menus, death...). */
    public void stop() {
        if (playing != null) { playing.stop(); playing = null; }
    }

    private static void setVolume(Clip c, double vol) {
        if (!c.isControlSupported(FloatControl.Type.MASTER_GAIN)) return;
        FloatControl gain = (FloatControl) c.getControl(FloatControl.Type.MASTER_GAIN);
        float db = (float) (20.0 * Math.log10(Math.max(0.0001, vol)));
        gain.setValue(Math.max(gain.getMinimum(), Math.min(gain.getMaximum(), db)));
    }

    private static Clip open(String name) {
        // [LESSON: DSA | Array]
        // data stores indexed byte data in a fixed-length array.
        byte[] data = null;
        for (String res : new String[] {"/assets/audio/" + name + ".wav", "/sfx/" + name + ".wav"}) {
            try (InputStream in = Footsteps.class.getResourceAsStream(res)) {
                if (in != null) { data = readAll(in); break; }
            } catch (Exception e) { /* next location */ }
        }
        if (data == null)
            for (String path : new String[] {"res/sfx/" + name + ".wav", "src/assets/audio/" + name + ".wav", "assets/audio/" + name + ".wav"}) {
                File f = new File(path);
                if (!f.exists()) continue;
                try (InputStream in = new FileInputStream(f)) { data = readAll(in); break; } catch (Exception e) { /* next */ }
            }
        if (data == null) { System.err.println("[Footsteps] " + name + ".wav not found (put it in src/assets/audio/)"); return null; }
        try (AudioInputStream ais = AudioSystem.getAudioInputStream(new ByteArrayInputStream(data))) {
            Clip c = AudioSystem.getClip();
            c.open(ais);
            return c;
        } catch (Exception e) {
            System.err.println("[Footsteps] cannot play " + name + ".wav: " + e);
            return null;
        }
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
