package filecode;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Clip;
import javax.sound.sampled.LineEvent;

/**
 * Plays a sound from a direction: left / right balance (pan) plus an optional "muffled through walls" low-pass.
 * Sound.play has no pan, so this loads the WAV itself, mixes it to stereo in memory and plays it as a Clip.
 * Files live in src/assets/audio/<name>.wav (any WAV Java can read; mono or stereo).
 */
public final class AtmoSound {
    // [LESSON: OOP 1 | Encapsulation]
    // Private state; related fields are managed within this class.
    // [LESSON: DSA | HashMap]
    // Hash-based key/value lookup.
    private static final Map<String, short[][]> CACHE = new HashMap<>();   // name -> {left, right}; a miss is cached as null
    private static final float RATE = 44100f;

    private AtmoSound() {
    }

    /** @param pan -1 = hard left, 0 = centre, +1 = hard right.  @param muffle 0 = clear, 1 = very dull (far away / behind a wall) */
    public static void play(String name, double volume, double pan, double muffle) {
        // [LESSON: DSA | 2D array]
        // src stores indexed short data in nested arrays.
        final short[][] src = load(name);
        if (src == null) return;
        final double v = Math.max(0, Math.min(1, volume));
        final double p = Math.max(-1, Math.min(1, pan));
        final double gl = v * Math.cos((p + 1) * Math.PI / 4), gr = v * Math.sin((p + 1) * Math.PI / 4);
        final double a = 1 - Math.max(0, Math.min(0.97, muffle));          // one-pole low-pass coefficient
        Thread t = new Thread(() -> {
            try {
                int n = src[0].length;

                // [LESSON: DSA | Array]
                // out stores indexed byte data in a fixed-length array.
                byte[] out = new byte[n * 4];
                double ll = 0, lr = 0;
                for (int i = 0; i < n; i++) {
                    ll += a * (src[0][i] - ll);
                    lr += a * (src[1][i] - lr);
                    int l = (int) Math.max(-32768, Math.min(32767, ll * gl)), r = (int) Math.max(-32768, Math.min(32767, lr * gr));
                    out[i * 4] = (byte) l;
                    out[i * 4 + 1] = (byte) (l >> 8);
                    out[i * 4 + 2] = (byte) r;
                    out[i * 4 + 3] = (byte) (r >> 8);
                }
                AudioFormat fmt = new AudioFormat(RATE, 16, 2, true, false);
                try (AudioInputStream ais = new AudioInputStream(new ByteArrayInputStream(out), fmt, n)) {
                    Clip clip = AudioSystem.getClip();
                    clip.open(ais);
                    clip.addLineListener(ev -> { if (ev.getType() == LineEvent.Type.STOP) clip.close(); });
                    clip.start();
                }
            } catch (Exception e) {
                System.err.println("[AtmoSound] " + name + ": " + e);
            }
        }, "atmo-" + name);
        t.setDaemon(true);
        t.start();
    }

    private static synchronized short[][] load(String name) {
        if (CACHE.containsKey(name)) return CACHE.get(name);

        // [LESSON: DSA | 2D array]
        // res stores indexed short data in nested arrays.
        short[][] res = null;
        try (InputStream in = AtmoSound.class.getResourceAsStream("/assets/audio/" + name + ".wav")) {
            if (in == null) System.err.println("[AtmoSound] " + name + ".wav not found (put it in src/assets/audio/)");
            else {
                // [LESSON: DSA | Array]
                // raw stores indexed byte data in a fixed-length array.
                byte[] raw = in.readAllBytes();
                try (AudioInputStream a0 = AudioSystem.getAudioInputStream(new ByteArrayInputStream(raw))) {
                    AudioFormat want = new AudioFormat(AudioFormat.Encoding.PCM_SIGNED, RATE, 16, a0.getFormat().getChannels(),
                            a0.getFormat().getChannels() * 2, RATE, false);
                    try (AudioInputStream a1 = AudioSystem.getAudioInputStream(want, a0)) {
                        ByteArrayOutputStream bo = new ByteArrayOutputStream();

                        // [LESSON: DSA | Array]
                        // buf stores indexed byte data in a fixed-length array.
                        byte[] buf = new byte[8192];
                        int k;
                        while ((k = a1.read(buf)) > 0) bo.write(buf, 0, k);

                        // [LESSON: DSA | Array]
                        // pcm stores indexed byte data in a fixed-length array.
                        byte[] pcm = bo.toByteArray();
                        int ch = want.getChannels(), n = pcm.length / (2 * ch);

                        // [LESSON: DSA | Array]
                        // l stores indexed short data in a fixed-length array.
                        short[] l = new short[n], r = new short[n];
                        for (int i = 0; i < n; i++) {
                            l[i] = (short) ((pcm[i * 2 * ch] & 255) | (pcm[i * 2 * ch + 1] << 8));
                            r[i] = ch > 1 ? (short) ((pcm[i * 2 * ch + 2] & 255) | (pcm[i * 2 * ch + 3] << 8)) : l[i];
                        }
                        res = new short[][] { l, r };
                    }
                }
            }
        } catch (Exception e) {
            System.err.println("[AtmoSound] cannot read " + name + ": " + e);
        }
        CACHE.put(name, res);
        return res;
    }
}
