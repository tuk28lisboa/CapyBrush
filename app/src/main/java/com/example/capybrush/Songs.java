package com.example.capybrush;

import java.util.Random;

/**
 * Synthesizes the tooth-brushing songs (original tune, no audio files needed).
 * Everything is generated as 16-bit mono PCM, so it works on any Android version.
 *
 * Timeline of a song:  [ cheerful body ][ rising crescendo ][ BIG CHORD at 0:00 ][ twinkling tail ]
 */
final class Songs {
    static final int SR = 22050;
    private static final int TS = 4096;
    private static final float[] SIN = new float[TS];
    private static final int[] SCALE = {0, 2, 4, 5, 7, 9, 11};

    static {
        for (int i = 0; i < TS; i++) SIN[i] = (float) Math.sin(2 * Math.PI * i / TS);
    }

    // Melody as {midiNote, lengthInEighths}; note 0 = rest. 8 bars of 8 eighths = 16 seconds.
    private static final int[][] MEL = {
            {76, 1}, {76, 1}, {79, 2}, {76, 1}, {76, 1}, {79, 2},
            {81, 2}, {79, 2}, {76, 2}, {72, 2},
            {74, 1}, {74, 1}, {77, 2}, {74, 1}, {74, 1}, {77, 2},
            {79, 4}, {76, 2}, {0, 2},
            {84, 1}, {81, 1}, {84, 2}, {81, 1}, {77, 1}, {81, 2},
            {79, 2}, {76, 2}, {72, 2}, {76, 2},
            {77, 2}, {81, 2}, {79, 2}, {77, 2},
            {76, 2}, {74, 2}, {72, 4}
    };
    private static final int[] BASS = {60, 60, 55, 60, 53, 60, 53, 60};

    private static double hz(int midi) {
        return 440.0 * Math.pow(2.0, (midi - 69) / 12.0);
    }

    /**
     * @param totalSec  moment of the final chord (the countdown reaches 0:00 here)
     * @param finaleSec length of the rising crescendo before that moment
     * @param tailSec   ring-out after the chord (during the celebration)
     */
    static short[] make(int totalSec, int finaleSec, double tailSec) {
        int n = (int) ((totalSec + tailSec) * SR);
        short[] b = new short[n];
        Random rnd = new Random(7);
        double eighth = 0.25; // 120 bpm
        double bodyEnd = totalSec - finaleSec;

        // ---- cheerful body ----
        double t = 0;
        while (t < bodyEnd - 1e-6) {
            int pos = 0;
            for (int[] m : MEL) {
                double st = t + pos * eighth;
                if (st >= bodyEnd) break;
                if (m[0] > 0) note(b, st, m[1] * eighth * 0.95, hz(m[0]), 0.30f, 0);
                pos += m[1];
            }
            for (int bar = 0; bar < 8; bar++) {
                double bt = t + bar * 8 * eighth;
                int root = BASS[bar];
                for (int k = 0; k < 8; k += 2) {
                    double st = bt + k * eighth;
                    if (st >= bodyEnd) break;
                    int midi = (k % 4 == 0) ? root : root + 7;
                    note(b, st, eighth * 1.6, hz(midi), 0.22f, 1);
                    if (k == 2 || k == 6) noise(b, st, 0.04, 0.07f, 60, 1.0, rnd);
                }
            }
            t += 64 * eighth;
        }

        // ---- rising crescendo ----
        int nF = finaleSec * 4;
        for (int i = 0; i < nF; i++) {
            double st = bodyEnd + i * eighth;
            double frac = (double) i / nF;
            int midi = 60 + 12 * ((i / 7) % 3) + SCALE[i % 7];
            note(b, st, eighth * 1.2, hz(midi), (float) (0.25 + 0.35 * frac), 0);
            if (i % 2 == 0) {
                int root = (i % 8 < 4) ? 60 : 55;
                note(b, st, eighth * 1.6, hz(root), (float) (0.18 + 0.14 * frac), 1);
            }
        }
        for (int j = 0; j < nF * 2; j++) { // snare roll that gets faster and louder
            double frac = (double) j / (nF * 2);
            if (frac < 0.4 && j % 2 == 1) continue;
            if (frac < 0.7 && j % 4 == 3) continue;
            noise(b, bodyEnd + j * 0.125, 0.07, (float) (0.05 + 0.22 * frac), 35, 1.0, rnd);
        }

        // ---- BIG finish: chord + boom + twinkles ----
        double T = totalSec;
        int[] chord = {72, 76, 79, 84};
        for (int m : chord) note(b, T, tailSec, hz(m), 0.20f, 0);
        note(b, T, tailSec, hz(48), 0.25f, 1);
        noise(b, T, 1.2, 0.35f, 4, 0.12, rnd);   // low "boom"
        noise(b, T, 0.5, 0.18f, 9, 1.0, rnd);    // crackle
        for (int k = 0; k < 14; k++) {
            double st = T + 0.12 + k * 0.22;
            int midi = 84 + SCALE[rnd.nextInt(7)] + (rnd.nextBoolean() ? 0 : 12);
            if (midi > 100) midi -= 12;
            note(b, st, 0.4, hz(midi), 0.11f, 0);
        }
        return b;
    }

    private static void mix(short[] b, int idx, double v) {
        int x = b[idx] + (int) v;
        if (x > 32767) x = 32767;
        if (x < -32768) x = -32768;
        b[idx] = (short) x;
    }

    /** kind 0 = music-box bell, kind 1 = soft plucked bass. */
    private static void note(short[] b, double t0, double dur, double f, float amp, int kind) {
        int s = (int) (t0 * SR);
        int n = (int) (dur * SR);
        if (s >= b.length || n <= 0) return;
        if (s + n > b.length) n = b.length - s;
        double step = f * TS / SR;
        double ph = 0;
        double k = (kind == 0) ? (dur > 1.0 ? 1.4 : 3.2) : 8.0;
        double decay = Math.exp(-k / SR);
        double env = 1.0;
        int atk = (int) (0.006 * SR);
        int rel = (int) (0.03 * SR);
        for (int i = 0; i < n; i++) {
            double e = env;
            if (i < atk) e *= (double) i / atk;
            if (i > n - rel) e *= (double) (n - i) / rel;
            int i1 = (int) ph & (TS - 1);
            int i2 = (int) (ph * 2) & (TS - 1);
            int i3 = (int) (ph * 3) & (TS - 1);
            double v = (kind == 0)
                    ? (SIN[i1] + 0.35 * SIN[i2] + 0.12 * SIN[i3]) / 1.47
                    : (SIN[i1] + 0.3 * SIN[i2]) / 1.3;
            mix(b, s + i, v * e * amp * 32767.0);
            ph += step;
            env *= decay;
        }
    }

    /** Noise burst; lp = 1.0 is white noise, small values give a low rumble. */
    private static void noise(short[] b, double t0, double dur, float amp, double decay, double lp, Random r) {
        int s = (int) (t0 * SR);
        int n = (int) (dur * SR);
        if (s >= b.length || n <= 0) return;
        if (s + n > b.length) n = b.length - s;
        double d = Math.exp(-decay / SR);
        double env = 1.0;
        double y = 0;
        for (int i = 0; i < n; i++) {
            double x = r.nextDouble() * 2 - 1;
            y += lp * (x - y);
            mix(b, s + i, y * env * amp * 32767.0);
            env *= d;
        }
    }
}
