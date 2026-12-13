package com.lanchess.client.ui;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Clip;
import java.util.EnumMap;
import java.util.Map;
import java.util.Random;
import java.util.prefs.Preferences;

/**
 * Sound effects synthesized in code (no audio files). Clips are built on a background thread at
 * start-up; without a sound device every call silently does nothing.
 */
public final class Sounds {
    private Sounds() {}

    public enum Effect { MOVE, CAPTURE, CHECK, CASTLE, GAME_START, WIN, LOSE, DRAW, NOTIFY, LOW_TIME }

    static final float RATE = 44_100f;
    private static final Preferences PREFS = Preferences.userNodeForPackage(Sounds.class);
    private static final Map<Effect, Clip> CLIPS = new EnumMap<>(Effect.class);
    private static volatile boolean ready;
    private static volatile boolean enabled = PREFS.getBoolean("sound", true);

    /** Prepares all clips in the background. Safe to call more than once. */
    public static void init() {
        Thread.ofVirtual().start(() -> {
            synchronized (CLIPS) {
                if (ready) return;
                AudioFormat fmt = new AudioFormat(RATE, 16, 1, true, false);
                for (Effect e : Effect.values()) {
                    try {
                        byte[] pcm = toBytes(render(e));
                        Clip c = AudioSystem.getClip();
                        c.open(fmt, pcm, 0, pcm.length);
                        CLIPS.put(e, c);
                    } catch (Exception | LinkageError ex) {
                        break; // no usable audio device: stay silent
                    }
                }
                ready = true;
            }
        });
    }

    public static void play(Effect e) {
        if (!enabled || !ready) return;
        Clip c = CLIPS.get(e);
        if (c == null) return;
        try {
            c.stop();
            c.setFramePosition(0);
            c.start();
        } catch (RuntimeException ignored) {
            // audio device went away
        }
    }

    public static boolean enabled() {
        return enabled;
    }

    public static void setEnabled(boolean on) {
        enabled = on;
        PREFS.putBoolean("sound", on);
    }

    // ------------------------------------------------------------------ synthesis

    /** Renders an effect as normalized mono samples in [-1, 1]. */
    static double[] render(Effect e) {
        double[] out = switch (e) {
            case MOVE -> knock(0, 1.0, 1.0, 7);
            case CAPTURE -> mix(knock(0, 1.0, 1.05, 11), knock(0.04, 0.6, 0.9, 5));
            case CASTLE -> mix(knock(0, 0.9, 1.0, 7), knock(0.08, 0.85, 0.94, 9));
            case CHECK -> mix(knock(0, 1.0, 1.0, 7), mix(knock(0.15, 0.35, 2.2, 3), knock(0.26, 0.3, 1.9, 4)));
            case GAME_START -> seq(new double[]{523.25, 659.25, 783.99}, 0.09, 0.35, 0.6);
            case WIN -> seq(new double[]{523.25, 659.25, 783.99, 1046.5}, 0.11, 0.6, 0.6);
            case LOSE -> seq(new double[]{587.33, 493.88, 440.0, 349.23}, 0.15, 0.7, 0.55);
            case DRAW -> seq(new double[]{587.33, 587.33}, 0.18, 0.5, 0.55);
            case NOTIFY -> mix(bell(0, 1318.5, 0.35, 0.45), bell(0.08, 1760, 0.4, 0.35));
            case LOW_TIME -> bell(0, 2093, 0.06, 0.6);
        };
        return normalize(fadeIn(out), 0.85);
    }

    /**
     * A soft wooden knock, like a piece set down on a board: a short, smoothed noise burst rings a
     * few resonant modes; the low ones ring longest and the highs die out fast, so it sounds round.
     * @param pitch mode frequency factor, 1 = normal
     */
    private static double[] knock(double at, double gain, double pitch, long seed) {
        int start = (int) (at * RATE), len = (int) (0.2 * RATE);
        double[] out = new double[start + len];
        double[] freqs = {170 * pitch, 430 * pitch, 900 * pitch, 1700 * pitch};
        double[] bandwidths = {45, 90, 220, 500}; // Hz: narrower rings longer
        double[] amps = {1.0, 0.55, 0.18, 0.05};
        Random rnd = new Random(seed);
        double[] exc = new double[len];
        int burst = (int) (0.004 * RATE);
        double lp = 0;
        for (int i = 0; i < burst; i++) {
            lp += 0.3 * ((rnd.nextDouble() * 2 - 1) - lp); // one-pole low-pass
            exc[i] = lp * Math.sin(Math.PI * i / burst);
        }
        for (int k = 0; k < freqs.length; k++) { // two-pole resonator per mode
            double r = Math.exp(-Math.PI * bandwidths[k] / RATE), w = 2 * Math.PI * freqs[k] / RATE;
            double c1 = 2 * r * Math.cos(w), c2 = -r * r, y1 = 0, y2 = 0;
            for (int i = 0; i < len; i++) {
                double y = (1 - r) * exc[i] + c1 * y1 + c2 * y2;
                y2 = y1;
                y1 = y;
                out[start + i] += gain * amps[k] * y;
            }
        }
        return out;
    }

    /** A soft bell: sine plus an octave, exponentially decaying. */
    private static double[] bell(double at, double freq, double length, double gain) {
        int start = (int) (at * RATE);
        int n = start + (int) (length * RATE);
        double[] out = new double[n];
        for (int i = start; i < n; i++) {
            double t = (i - start) / RATE;
            double env = Math.exp(-t / (length / 4)) * Math.min(1, t / 0.004);
            out[i] = gain * env * (Math.sin(2 * Math.PI * freq * t) + 0.3 * Math.sin(4 * Math.PI * freq * t));
        }
        return out;
    }

    private static double[] seq(double[] freqs, double step, double tail, double gain) {
        double[] out = new double[0];
        for (int i = 0; i < freqs.length; i++) out = mix(out, bell(i * step, freqs[i], tail, gain));
        return out;
    }

    private static double[] mix(double[] a, double[] b) {
        double[] out = new double[Math.max(a.length, b.length)];
        for (int i = 0; i < out.length; i++) out[i] = (i < a.length ? a[i] : 0) + (i < b.length ? b[i] : 0);
        return out;
    }

    private static double[] fadeIn(double[] s) {
        int n = Math.min(s.length, 40);
        for (int i = 0; i < n; i++) s[i] *= i / (double) n;
        return s;
    }

    private static double[] normalize(double[] s, double peak) {
        double max = 1e-9;
        for (double v : s) max = Math.max(max, Math.abs(v));
        for (int i = 0; i < s.length; i++) s[i] = s[i] / max * peak;
        return s;
    }

    static byte[] toBytes(double[] s) {
        byte[] b = new byte[s.length * 2];
        for (int i = 0; i < s.length; i++) {
            int v = (int) Math.round(Math.max(-1, Math.min(1, s[i])) * 32767);
            b[2 * i] = (byte) v;
            b[2 * i + 1] = (byte) (v >> 8);
        }
        return b;
    }
}
