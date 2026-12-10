package com.example.capybrush;

import java.io.IOException;
import java.io.InputStream;

/**
 * Mesh-warp "rig" for the capybara pictures. Pure Java (no Android classes).
 *
 * The picture is 303 x 508 "art units". It is drawn as a (MX x MY) mesh and every vertex is
 * nudged a little each frame: breathing / jumping (stretch), head tilt, the brush scrubbing,
 * and puffing cheeks. A silhouette mask keeps the wall behind the capybara still.
 *
 * Poses: 0 = brush in front, 1 = brush on the left, 2 = brush on the right, 3 = rinse (cheeks).
 */
final class Rig {
    static final int W = 303, H = 508, MX = 60, MY = 100;
    static final int NC = MX + 1, NV = (MX + 1) * (MY + 1);

    // brush "scrub" areas per pose: centre x, y, sigma x, sigma y, direction x, y
    private static final float[][] BRUSH = {
            {108f, 272f, 52f, 34f, 1.00f, 0.00f},
            {98f, 276f, 48f, 38f, 0.86f, -0.50f},
            {215f, 276f, 44f, 40f, 1.00f, 0.12f}};
    private static final float[] CHEEK_L = {95f, 252f};
    private static final float[] CHEEK_R = {222f, 252f};
    private static final float CHEEK_SIGMA = 32f;

    private final float[] X = new float[NV], Y = new float[NV];
    private final float[] sBody = new float[NV], sTilt = new float[NV];
    private final float[][] wm = new float[4][];
    private final float[][] gBrush = new float[3][];
    private final float[] cLx = new float[NV], cLy = new float[NV], cRx = new float[NV], cRy = new float[NV];
    private final float[] wc = new float[NV];
    /** Displacement (art units) computed by the last call to fill(). */
    final float[] dx = new float[NV], dy = new float[NV];

    Rig(InputStream masks) throws IOException {
        byte[] all = new byte[3 * NV];
        int off = 0;
        while (off < all.length) {
            int n = masks.read(all, off, all.length - off);
            if (n < 0) throw new IOException("mask data too short");
            off += n;
        }
        for (int p = 0; p < 3; p++) {
            wm[p] = new float[NV];
            for (int v = 0; v < NV; v++) wm[p][v] = (all[p * NV + v] & 0xFF) / 255f;
        }
        wm[3] = wm[0];
        for (int j = 0; j <= MY; j++) {
            for (int i = 0; i <= MX; i++) {
                int v = j * NC + i;
                X[v] = i * (float) W / MX;
                Y[v] = j * (float) H / MY;
                sBody[v] = smooth(412f, 150f, Y[v]);
                sTilt[v] = smooth(330f, 250f, Y[v]);
            }
        }
        for (int p = 0; p < 3; p++) {
            gBrush[p] = new float[NV];
            float[] b = BRUSH[p];
            for (int v = 0; v < NV; v++) {
                float a = (X[v] - b[0]) / b[2], c = (Y[v] - b[1]) / b[3];
                gBrush[p][v] = (float) Math.exp(-(a * a + c * c) / 2.0);
            }
        }
        for (int v = 0; v < NV; v++) {
            float att = 1f - (float) Math.exp(-(((X[v] - 68f) * (X[v] - 68f) + (Y[v] - 282f) * (Y[v] - 282f))
                    / (2.0 * 30.0 * 30.0)));
            float sg2 = 2f * CHEEK_SIGMA * CHEEK_SIGMA;
            float lx = X[v] - CHEEK_L[0], ly = Y[v] - CHEEK_L[1];
            float gl = (float) Math.exp(-(lx * lx + ly * ly) / sg2) * att;
            cLx[v] = lx / CHEEK_SIGMA * gl;
            cLy[v] = ly / CHEEK_SIGMA * gl;
            float rx = X[v] - CHEEK_R[0], ry = Y[v] - CHEEK_R[1];
            float gr = (float) Math.exp(-(rx * rx + ry * ry) / sg2) * att;
            cRx[v] = rx / CHEEK_SIGMA * gr;
            cRy[v] = ry / CHEEK_SIGMA * gr;
            wc[v] = Math.max(0.35f, Math.min(1f, wm[0][v]));
        }
    }

    private static float smooth(float e0, float e1, float x) {
        float t = (x - e0) / (e1 - e0);
        if (t < 0f) t = 0f;
        if (t > 1f) t = 1f;
        return t * t * (3f - 2f * t);
    }

    /**
     * @param up     stretch upwards (art units) - breathing, hopping
     * @param sq     squash (+ = thinner / - = wider)
     * @param tilt   head tilt in radians (+ = clockwise)
     * @param scrub  brush scrubbing offset (art units) along the brush direction
     * @param boff   extra vertical brush offset (art units)
     * @param cl,cr  left / right cheek puff (art units), pose 3 only
     * @param ox,oy,scale  art-to-screen transform
     */
    void fill(float[] verts, int pose, float up, float sq, float tilt, float scrub, float boff,
              float cl, float cr, float ox, float oy, float scale) {
        float[] w = wm[pose];
        float[] g = pose < 3 ? gBrush[pose] : null;
        float ux = pose < 3 ? BRUSH[pose][4] : 0f, uy = pose < 3 ? BRUSH[pose][5] : 0f;
        boolean cheeks = pose == 3 && (cl != 0f || cr != 0f);
        for (int v = 0; v < NV; v++) {
            float s = sBody[v], st = sTilt[v], wv = w[v];
            float ddx = wv * (-sq * (X[v] - 150f) * s - tilt * (Y[v] - 330f) * st);
            float ddy = wv * (-up * s + tilt * (X[v] - 150f) * st);
            if (g != null) {
                float gv = g[v];
                ddx += scrub * ux * gv;
                ddy += scrub * uy * gv + boff * gv;
            }
            if (cheeks) {
                ddx += (cl * cLx[v] + cr * cRx[v]) * wc[v];
                ddy += (cl * cLy[v] + cr * cRy[v]) * wc[v];
            }
            dx[v] = ddx;
            dy[v] = ddy;
            verts[2 * v] = ox + (X[v] + ddx) * scale;
            verts[2 * v + 1] = oy + (Y[v] + ddy) * scale;
        }
    }

    /** Bilinear sample of the last computed displacement at an art-unit position. */
    float sampleDx(float x, float y) {
        return sample(dx, x, y);
    }

    float sampleDy(float x, float y) {
        return sample(dy, x, y);
    }

    private static float sample(float[] a, float x, float y) {
        float fi = x / ((float) W / MX), fj = y / ((float) H / MY);
        int i0 = (int) Math.floor(fi), j0 = (int) Math.floor(fj);
        if (i0 < 0) i0 = 0;
        if (j0 < 0) j0 = 0;
        if (i0 > MX - 1) i0 = MX - 1;
        if (j0 > MY - 1) j0 = MY - 1;
        float a1 = fi - i0, b1 = fj - j0;
        int v = j0 * NC + i0;
        return a[v] * (1 - a1) * (1 - b1) + a[v + 1] * a1 * (1 - b1)
                + a[v + NC] * (1 - a1) * b1 + a[v + NC + 1] * a1 * b1;
    }
}
