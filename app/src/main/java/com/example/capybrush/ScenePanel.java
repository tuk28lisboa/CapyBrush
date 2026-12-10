package com.example.capybrush;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.media.MediaPlayer;
import android.os.Build;
import android.speech.tts.TextToSpeech;
import android.view.MotionEvent;
import android.view.View;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Locale;
import java.util.Random;

/**
 * The whole app: draws the capybara pictures (warped every frame so they move), runs the 2:00
 * brushing and 0:30 rinsing countdowns, plays the songs and throws fireworks, flowers and leaves
 * at the end of each one. Only uses Canvas calls that exist on Android 4.4 (API 19) and older.
 */
public class ScenePanel extends View {

    // ---- texts (change these to translate the app) ----
    static final String T_TITLE = "Hora de escovar!";
    static final String T_SUB = "Vamos deixar os dentes a brilhar!";
    static final String T_START = "Toca para começar!";
    static final String T_LOADING = "A preparar...";
    // One text per 13-second step. Brush position = index % 3: 0 front, 1 left, 2 right.
    static final String[] T_STEPS = {
            "Frente", "Esquerda", "Direita",
            "Baixo", "Esquerda", "Direita",
            "Cima", "Esquerda", "Direita"};
    static final float STEP_SEC = 13f;
    static final String T_PRAISE = "Muito bem, Íris!";
    static final String T_RINSE_NEXT = "Agora bochecha o líquido!";
    static final String T_RINSE_BTN = "Toca para bochechar!";
    static final String T_RINSE = "Bochecha, bochecha!";
    static final String T_DONE_SUB = "Dentes brilhantes!";
    static final String T_AGAIN = "Toca para repetir";
    // "Esquerda"/"Direita" are as seen on the screen, like a mirror. Set to true to swap them.
    static final boolean SWAP_LEFT_RIGHT = false;

    // ---- timing ----
    static final int READY = 0, BRUSH = 1, CELEB1 = 2, RINSE = 3, CELEB2 = 4, DONE = 5, RINSE_WAIT = 6;
    static final int BRUSH_SEC = 120, RINSE_SEC = 30;
    static final int BRUSH_FINALE = 8, RINSE_FINALE = 6;
    static final double TAIL_SEC = 3.5;
    static final float CELEB_SEC = 3.5f;
    static final float FADE_SEC = 0.35f;   // cross-fade between the brush pictures

    // ---- colours ----
    static final int WHITE = 0xFFFFFFFF;
    static final int LIQUID = 0xFFE8344E; // red strawberry juice
    static final int[] FIREWORK = {0xFFFF5C8A, 0xFFFFD84D, 0xFF5CE1E6, 0xFFB68CFF, 0xFFFF9A52, 0xFF7BE35A, 0xFFFFFFFF};
    static final int[] FLOWER = {0xFFFF7EB6, 0xFFFFD84D, 0xFFFFFFFF, 0xFFB68CFF, 0xFFFF9A52, 0xFFFF6B6B};
    static final int[] LEAF = {0xFF5CB85C, 0xFF8BD450, 0xFF3E9E5A, 0xFFE8A33D, 0xFFB7D94C};

    // where things sit in the picture (art units, the picture is 303 x 508)
    static final float CUP_X = 68f, CUP_Y = 268f, CUP_SCALE = 1.25f;
    static final float PAW_X = 34f, PAW_Y = 254f;
    static final float MOUTH_X = 150f, MOUTH_Y = 262f;

    static final class P {
        int type; // 0 spark, 1 flower, 2 leaf, 3 foam bubble, 4 red droplet
        float x, y, vx, vy, rot, vr, t, life, size, ph;
        int color;
    }

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint meshPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint spritePaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final RectF rf = new RectF();
    private final Path path = new Path();
    private final Random rnd = new Random();
    private final ArrayList<P> parts = new ArrayList<P>();

    private int state = READY;
    private float phaseT = 0f;
    private float anim = 0f;
    private float inten = 0f;
    private float burstAcc, flowerAcc, leafAcc, bubAcc, dropAcc;
    private long lastNanos = 0;
    private boolean paused = false;

    private int w, h;
    private float u = 1f;
    private Shader bgShader;

    // picture ("card") placement
    private float cardX, cardY, cardW, cardH, sc = 1f;

    // capybara pictures + rig
    private volatile boolean artDone, artReady;
    private Bitmap[] poseBmp;      // 0 front, 1 left, 2 right, 3 rinse
    private Bitmap pawBmp, cupBmp;
    private Rig rig;
    private final float[] verts = new float[Rig.NV * 2];
    private int curPose = 0, prevPose = 0;
    private float fade = 1f, hop = 0f, boff = 0f;
    private float mUp, mSq, mTilt, mScrub, mCl, mCr;
    private float ovX, ovY;

    private volatile short[] songBrush, songRinse;
    private SongPlayer player;

    private long downTime;
    private boolean downOnReset;

    // voice: a cartoon-ish Portuguese voice for the praise
    private TextToSpeech tts;
    private volatile boolean ttsInit;
    private boolean ttsConfigured, ttsUsable;
    private MediaPlayer voicePlayer;

    public ScenePanel(Context ctx) {
        super(ctx);
        if (Build.VERSION.SDK_INT < 18) {
            // drawBitmapMesh is not hardware accelerated before Android 4.3
            setLayerType(LAYER_TYPE_SOFTWARE, null);
        }
        fill.setStyle(Paint.Style.FILL);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
        line.setStrokeJoin(Paint.Join.ROUND);
        tp.setTextAlign(Paint.Align.CENTER);
        tp.setTypeface(Typeface.DEFAULT_BOLD);
        tp.setStrokeJoin(Paint.Join.ROUND);
        initVoice(ctx);

        // Build the songs in the background while the child sees the title screen.
        Thread gen = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    songBrush = Songs.make(BRUSH_SEC, BRUSH_FINALE, TAIL_SEC);
                    songRinse = Songs.make(RINSE_SEC, RINSE_FINALE, TAIL_SEC);
                } catch (Throwable ignored) {
                    songBrush = new short[0];
                    songRinse = new short[0];
                }
            }
        });
        gen.setDaemon(true);
        gen.start();

        // Load the capybara pictures in the background too.
        Thread art = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    BitmapFactory.Options o = new BitmapFactory.Options();
                    o.inScaled = false;
                    o.inPreferredConfig = Bitmap.Config.ARGB_8888;
                    android.content.res.Resources r = getResources();
                    Bitmap[] b = new Bitmap[4];
                    b[0] = BitmapFactory.decodeResource(r, R.drawable.capy_p0, o);
                    b[1] = BitmapFactory.decodeResource(r, R.drawable.capy_p1, o);
                    b[2] = BitmapFactory.decodeResource(r, R.drawable.capy_p2, o);
                    b[3] = BitmapFactory.decodeResource(r, R.drawable.capy_rinse, o);
                    pawBmp = BitmapFactory.decodeResource(r, R.drawable.capy_paw, o);
                    cupBmp = BitmapFactory.decodeResource(r, R.drawable.capy_cup, o);
                    InputStream in = r.openRawResource(R.raw.capy_masks);
                    try {
                        rig = new Rig(in);
                    } finally {
                        in.close();
                    }
                    poseBmp = b;
                    artReady = b[0] != null && b[1] != null && b[2] != null && b[3] != null
                            && pawBmp != null && cupBmp != null;
                } catch (Throwable ignored) {
                    artReady = false;
                }
                artDone = true;
            }
        });
        art.setDaemon(true);
        art.start();
    }

    // ------------------------------------------------------------------ lifecycle

    void pauseAll() {
        paused = true;
        if (player != null) player.pause();
    }

    void resumeAll() {
        paused = false;
        lastNanos = System.nanoTime();
        if (player != null) player.resume();
        invalidate();
    }

    void release() {
        if (player != null) player.stop();
        player = null;
        stopVoice();
        try {
            if (tts != null) tts.shutdown();
        } catch (Exception ignored) {
        }
        tts = null;
    }

    // ------------------------------------------------------------------ voice

    private void initVoice(Context ctx) {
        try {
            tts = new TextToSpeech(ctx.getApplicationContext(), new TextToSpeech.OnInitListener() {
                @Override
                public void onInit(int status) {
                    ttsInit = (status == TextToSpeech.SUCCESS);
                }
            });
        } catch (Exception e) {
            tts = null;
        }
    }

    /** Picks Portuguese (Portugal, else Brazil) and a high, bouncy cartoon pitch. */
    @SuppressWarnings("deprecation")
    private void prepareVoice() {
        if (ttsConfigured || tts == null || !ttsInit) return;
        ttsConfigured = true;
        try {
            int r = tts.setLanguage(new Locale("pt", "PT"));
            if (r < 0) r = tts.setLanguage(new Locale("pt", "BR"));
            if (r < 0) return; // no Portuguese voice installed: stay silent
            tts.setPitch(1.8f);
            tts.setSpeechRate(1.05f);
            ttsUsable = true;
        } catch (Exception ignored) {
        }
    }

    @SuppressWarnings("deprecation")
    private void sayPraise() {
        // 1) If you add a recording at app/src/main/res/raw/muito_bem_iris.mp3 (or .ogg/.wav), it is used.
        try {
            int id = getResources().getIdentifier("muito_bem_iris", "raw", getContext().getPackageName());
            if (id != 0) {
                stopVoice();
                voicePlayer = MediaPlayer.create(getContext(), id);
                if (voicePlayer != null) {
                    voicePlayer.start();
                    return;
                }
            }
        } catch (Exception ignored) {
        }
        // 2) Otherwise the phone's Portuguese text-to-speech, with a raised pitch.
        prepareVoice();
        if (ttsUsable) {
            try {
                tts.speak(T_PRAISE, TextToSpeech.QUEUE_FLUSH, null);
            } catch (Exception ignored) {
            }
        }
    }

    private void stopVoice() {
        try {
            if (voicePlayer != null) {
                voicePlayer.release();
                voicePlayer = null;
            }
        } catch (Exception ignored) {
        }
        try {
            if (tts != null && ttsUsable) tts.stop();
        } catch (Exception ignored) {
        }
    }

    // ------------------------------------------------------------------ layout

    @Override
    protected void onSizeChanged(int nw, int nh, int ow, int oh) {
        w = nw;
        h = nh;
        u = Math.min(w, h) / 1000f;
        bgShader = new LinearGradient(0, 0, 0, h, 0xFF9ADCF7, 0xFFFFF3D9, Shader.TileMode.CLAMP);
        sc = Math.min(w / (float) Rig.W, h / (float) Rig.H);
        cardW = Rig.W * sc;
        cardH = Rig.H * sc;
        cardX = (w - cardW) / 2f;
        cardY = (h - cardH) / 2f;
    }

    // ------------------------------------------------------------------ game logic

    private boolean ready() {
        return songBrush != null && songRinse != null && artDone;
    }

    private void playSong(short[] pcm) {
        if (player != null) player.stop();
        player = null;
        if (pcm != null && pcm.length > 0) {
            player = new SongPlayer(pcm);
            player.start();
        }
    }

    private void startBrush() {
        state = BRUSH;
        phaseT = 0;
        inten = 0;
        parts.clear();
        curPose = prevPose = 0;
        fade = 1f;
        hop = 0f;
        boff = 0f;
        prepareVoice();
        playSong(songBrush);
    }

    private void startRinse() {
        state = RINSE;
        phaseT = 0;
        inten = 0;
        playSong(songRinse);
    }

    private void resetAll() {
        if (player != null) player.stop();
        player = null;
        stopVoice();
        state = READY;
        phaseT = 0;
        inten = 0;
        curPose = prevPose = 0;
        fade = 1f;
        hop = 0f;
        boff = 0f;
        parts.clear();
    }

    private int stepIndex() {
        return Math.min(T_STEPS.length - 1, (int) (phaseT / STEP_SEC));
    }

    /** Which picture to show for a brushing step: 0 front, 1 left, 2 right. */
    private int poseForStep(int step) {
        int m = step % 3;
        if (m == 0) return 0;
        boolean left = (m == 1);
        if (SWAP_LEFT_RIGHT) left = !left;
        return left ? 1 : 2;
    }

    private int targetPose() {
        if (state == BRUSH) return poseForStep(stepIndex());
        if (state == RINSE || state == RINSE_WAIT) return 3;
        return 0;
    }

    private void update(float dt) {
        anim += dt;

        // picture switching (cross-fade + a little hop)
        int tp = targetPose();
        if (tp != curPose) {
            prevPose = curPose;
            curPose = tp;
            fade = 0f;
            hop = 1f;
        }
        if (fade < 1f) fade = Math.min(1f, fade + dt / FADE_SEC);
        if (hop > 0f) hop = Math.max(0f, hop - dt * 3f);

        switch (state) {
            case BRUSH: {
                phaseT += dt;
                float rem = BRUSH_SEC - phaseT;
                inten = rem < BRUSH_FINALE ? 1f - rem / BRUSH_FINALE : 0f;
                // Baixo / Cima: the brush works a little lower / higher on the front teeth
                int step = stepIndex();
                float bt = (step == 3) ? 7f : (step == 6) ? -7f : 0f;
                boff += (bt - boff) * Math.min(1f, dt * 6f);
                if (rem <= 0) {
                    state = CELEB1;
                    phaseT = 0;
                    megaBurst();
                }
                break;
            }
            case CELEB1:
                phaseT += dt;
                inten = 1f;
                if (phaseT >= CELEB_SEC) {
                    // wait for a button press before the rinse, like at the start
                    state = RINSE_WAIT;
                    phaseT = 0;
                }
                break;
            case RINSE_WAIT:
                inten = 0.25f;
                break;
            case RINSE: {
                phaseT += dt;
                float rem = RINSE_SEC - phaseT;
                inten = rem < RINSE_FINALE ? 1f - rem / RINSE_FINALE : 0f;
                if (rem <= 0) {
                    state = CELEB2;
                    phaseT = 0;
                    megaBurst();
                }
                break;
            }
            case CELEB2:
                phaseT += dt;
                inten = 1f;
                if (phaseT >= CELEB_SEC) state = DONE;
                break;
            case DONE:
                inten = 0.35f;
                break;
            default:
                inten = 0f;
        }
        spawnEffects(dt);
        updateParticles(dt);
    }

    private void megaBurst() {
        sayPraise();
        for (int i = 0; i < 6; i++) {
            burst(w * (0.12f + 0.76f * rnd.nextFloat()), h * (0.10f + 0.40f * rnd.nextFloat()));
        }
    }

    private void spawnEffects(float dt) {
        if (state == BRUSH && parts.size() < 650) {
            bubAcc += dt * 6f;
            while (bubAcc >= 1f) {
                bubAcc -= 1f;
                spawnBubble();
            }
        }
        if (state == RINSE && parts.size() < 650) {
            dropAcc += dt * 7f;
            while (dropAcc >= 1f) {
                dropAcc -= 1f;
                spawnDrop();
            }
        }
        if (inten <= 0f || parts.size() > 650) return;
        burstAcc += dt * (0.5f + 5.5f * inten);
        while (burstAcc >= 1f) {
            burstAcc -= 1f;
            burst(w * (0.12f + 0.76f * rnd.nextFloat()), h * (0.10f + 0.45f * rnd.nextFloat()));
        }
        flowerAcc += dt * 26f * inten;
        while (flowerAcc >= 1f) {
            flowerAcc -= 1f;
            spawnWind(1);
        }
        leafAcc += dt * 26f * inten;
        while (leafAcc >= 1f) {
            leafAcc -= 1f;
            spawnWind(2);
        }
    }

    private void spawnBubble() {
        P p = new P();
        p.type = 3;
        p.x = cardX + (MOUTH_X + (rnd.nextFloat() - 0.5f) * 60f) * sc;
        p.y = cardY + (MOUTH_Y + (rnd.nextFloat() - 0.2f) * 14f) * sc;
        p.vx = (rnd.nextFloat() - 0.5f) * 30f * sc;
        p.vy = -(25f + rnd.nextFloat() * 45f) * sc;
        p.size = (2.5f + rnd.nextFloat() * 4.5f) * sc;
        p.life = 0.8f + rnd.nextFloat() * 0.7f;
        p.color = WHITE;
        parts.add(p);
    }

    private void spawnDrop() {
        P p = new P();
        p.type = 4;
        p.x = cardX + (CUP_X + (rnd.nextFloat() - 0.5f) * 40f) * sc;
        p.y = cardY + (CUP_Y - 55f) * sc;
        p.vx = (rnd.nextFloat() - 0.5f) * 70f * sc;
        p.vy = -(60f + rnd.nextFloat() * 70f) * sc;
        p.size = (1.8f + rnd.nextFloat() * 2.6f) * sc;
        p.life = 0.9f;
        p.color = LIQUID;
        parts.add(p);
    }

    private void burst(float cx, float cy) {
        int c1 = FIREWORK[rnd.nextInt(FIREWORK.length)];
        int c2 = FIREWORK[rnd.nextInt(FIREWORK.length)];
        int n = 34;
        for (int i = 0; i < n; i++) {
            P p = new P();
            p.type = 0;
            double a = i * 2 * Math.PI / n + rnd.nextFloat() * 0.2f;
            float sp = (180 + rnd.nextFloat() * 220) * u * (i % 2 == 0 ? 1f : 0.65f);
            p.x = cx;
            p.y = cy;
            p.vx = (float) Math.cos(a) * sp;
            p.vy = (float) Math.sin(a) * sp;
            p.life = 0.9f + rnd.nextFloat() * 0.8f;
            p.size = (5 + rnd.nextFloat() * 4) * u;
            p.color = (i % 2 == 0) ? c1 : c2;
            parts.add(p);
        }
    }

    private void spawnWind(int type) {
        P p = new P();
        boolean fromLeft = rnd.nextBoolean();
        p.type = type;
        p.size = (18 + rnd.nextFloat() * 22) * u;
        p.x = fromLeft ? -60 * u : w + 60 * u;
        p.y = rnd.nextFloat() * h * 0.95f;
        float sp = (260 + rnd.nextFloat() * 320) * u;
        p.vx = fromLeft ? sp : -sp;
        p.vy = (rnd.nextFloat() - 0.3f) * 60 * u;
        p.rot = rnd.nextFloat() * 360f;
        p.vr = (rnd.nextFloat() - 0.5f) * 500f;
        p.ph = rnd.nextFloat() * 6.28f;
        p.life = 12f;
        p.color = (type == 1) ? FLOWER[rnd.nextInt(FLOWER.length)] : LEAF[rnd.nextInt(LEAF.length)];
        parts.add(p);
    }

    private void updateParticles(float dt) {
        for (int i = parts.size() - 1; i >= 0; i--) {
            P p = parts.get(i);
            p.t += dt;
            if (p.type == 0) {
                p.x += p.vx * dt;
                p.y += p.vy * dt;
                p.vy += 260 * u * dt;
                p.vx *= 0.985f;
                if (p.t >= p.life) parts.remove(i);
            } else if (p.type == 3) {
                p.x += p.vx * dt;
                p.y += p.vy * dt;
                if (p.t >= p.life) parts.remove(i);
            } else if (p.type == 4) {
                p.x += p.vx * dt;
                p.y += p.vy * dt;
                p.vy += 300f * sc * dt;
                if (p.t >= p.life) parts.remove(i);
            } else {
                p.x += p.vx * dt;
                p.y += (p.vy + (float) Math.sin(p.t * 4 + p.ph) * 90 * u) * dt;
                p.vy += 30 * u * dt;
                p.rot += p.vr * dt;
                if (p.x < -100 * u || p.x > w + 100 * u || p.y > h + 100 * u || p.t > p.life) {
                    parts.remove(i);
                }
            }
        }
    }

    // ------------------------------------------------------------------ touch

    private boolean inReset(float x, float y) {
        float r = Math.min(w, h) * 0.07f;
        return x > w - 2 * r && y < 2 * r;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int a = e.getAction();
        if (a == MotionEvent.ACTION_DOWN) {
            downTime = System.currentTimeMillis();
            downOnReset = state != READY && inReset(e.getX(), e.getY());
            return true;
        }
        if (a == MotionEvent.ACTION_UP) {
            long held = System.currentTimeMillis() - downTime;
            if (downOnReset) {
                if (held >= 700) resetAll(); // grown-ups: long-press the corner to stop
            } else if (state == READY) {
                if (ready()) startBrush();
            } else if (state == RINSE_WAIT) {
                startRinse();
            } else if (state == DONE) {
                resetAll();
            }
            downOnReset = false;
            return true;
        }
        return true;
    }

    // ------------------------------------------------------------------ drawing

    @Override
    protected void onDraw(Canvas c) {
        long now = System.nanoTime();
        float dt = lastNanos == 0 ? 0f : Math.min(0.05f, (now - lastNanos) / 1e9f);
        lastNanos = now;
        if (!paused) update(dt);

        drawBackground(c);
        drawCard(c);
        drawParticles(c);
        drawHud(c);
        postInvalidateOnAnimation();
    }

    private void drawBackground(Canvas c) {
        fill.setShader(bgShader);
        fill.setColor(WHITE);
        c.drawRect(0, 0, w, h, fill);
        fill.setShader(null);

        // clouds
        for (int i = 0; i < 3; i++) {
            float span = w + 500 * u;
            float x = ((anim * (10 + i * 4) * u + i * 0.37f * span) % span) - 250 * u;
            float y = h * (0.07f + 0.13f * i) + 60 * u;
            fill.setColor(0xCCFFFFFF);
            ovalPlain(c, x, y, 110 * u, 36 * u);
            ovalPlain(c, x - 60 * u, y + 8 * u, 70 * u, 28 * u);
            ovalPlain(c, x + 70 * u, y + 10 * u, 80 * u, 30 * u);
        }
        // hills
        fill.setColor(0xFF9BDB8A);
        rf.set(-0.2f * w, 0.80f * h, 0.7f * w, 1.35f * h);
        c.drawOval(rf, fill);
        fill.setColor(0xFF7FCB78);
        rf.set(0.25f * w, 0.85f * h, 1.35f * w, 1.45f * h);
        c.drawOval(rf, fill);

        // floating bubbles
        line.setColor(0x99FFFFFF);
        line.setStrokeWidth(3 * u + 1);
        for (int i = 0; i < 9; i++) {
            float x = w * (0.08f + 0.105f * i) + (float) Math.sin(anim + i) * 14 * u;
            float y = h - ((anim * (28 + (i % 3) * 14) * u + i * 140 * u) % (h + 60 * u)) + 20 * u;
            c.drawCircle(x, y, (14 + (i % 4) * 7) * u, line);
        }
    }

    private void ovalPlain(Canvas c, float cx, float cy, float rx, float ry) {
        rf.set(cx - rx, cy - ry, cx + rx, cy + ry);
        c.drawOval(rf, fill);
    }

    // ---- the capybara picture ----

    private void computeMotion() {
        float t = anim;
        mScrub = 0f;
        mCl = 0f;
        mCr = 0f;
        float tau = (float) (2 * Math.PI);
        switch (state) {
            case BRUSH:
                mUp = 1.6f * (float) Math.sin(tau * 2.4f * t) + 1.2f + 7f * hop;
                mSq = 0.003f * (float) Math.sin(tau * 2.4f * t);
                mTilt = 0.012f * (float) Math.sin(tau * 1.1f * t);
                mScrub = 6f * (float) Math.sin(tau * 3.4f * t);
                break;
            case CELEB1:
            case CELEB2: {
                float j = Math.abs((float) Math.sin(tau * 1.5f * t));
                mUp = 22f * j - 4f * (float) Math.pow(1f - j, 8);
                mSq = 0.035f * j - 0.045f * (float) Math.pow(1f - j, 6);
                mTilt = 0.02f * (float) Math.sin(tau * 1.5f * t);
                mScrub = 7f * (float) Math.sin(tau * 6f * t);
                break;
            }
            case RINSE: {
                float sw = (float) Math.sin(tau * 1.6f * t);
                mCl = 13f * Math.max(0f, sw);
                mCr = 13f * Math.max(0f, -sw);
                mUp = 2f * (float) Math.sin(tau * 3.2f * t) + 1.5f + 6f * hop;
                mSq = 0f;
                mTilt = 0.03f * sw;
                break;
            }
            default: // READY, DONE: gentle breathing, little wiggle of the brush
                mUp = 1.6f + 1.6f * (float) Math.sin(tau * 0.6f * t);
                mSq = 0.004f * (float) Math.sin(tau * 0.6f * t);
                mTilt = 0.006f * (float) Math.sin(tau * 0.45f * t);
                mScrub = 1.5f * (float) Math.sin(tau * 1.2f * t);
        }
    }

    private void drawMesh(Canvas c, int p, int alpha) {
        if (poseBmp[p] == null) return;
        rig.fill(verts, p, mUp, mSq, mTilt, p < 3 ? mScrub : 0f, p == 0 ? boff : 0f,
                mCl, mCr, cardX, cardY, sc);
        meshPaint.setAlpha(alpha);
        c.drawBitmapMesh(poseBmp[p], Rig.MX, Rig.MY, verts, 0, null, 0, meshPaint);
        if (p == 3) {
            ovX = rig.sampleDx(CUP_X, CUP_Y);
            ovY = rig.sampleDy(CUP_X, CUP_Y);
        }
    }

    private void drawCard(Canvas c) {
        // soft shadow + white frame
        float pad = Math.max(4f, sc * 2f);
        fill.setColor(0x30000000);
        rf.set(cardX - pad + pad * 0.4f, cardY - pad + pad * 0.9f,
                cardX + cardW + pad + pad * 0.4f, cardY + cardH + pad + pad * 0.9f);
        c.drawRect(rf, fill);
        fill.setColor(WHITE);
        rf.set(cardX - pad, cardY - pad, cardX + cardW + pad, cardY + cardH + pad);
        c.drawRect(rf, fill);

        if (!artReady) {
            fill.setColor(0xFFD5ECFC);
            c.drawRect(cardX, cardY, cardX + cardW, cardY + cardH, fill);
            return;
        }

        c.save();
        c.clipRect(cardX, cardY, cardX + cardW, cardY + cardH);
        computeMotion();
        if (fade < 1f && prevPose != curPose) {
            drawMesh(c, prevPose, 255);
            drawMesh(c, curPose, (int) (255 * fade));
        } else {
            drawMesh(c, curPose, 255);
        }

        // the cup and the fist that holds it (rinse picture only)
        float oa = (curPose == 3) ? fade : (prevPose == 3 ? 1f - fade : 0f);
        if (oa > 0.01f) drawCupAndPaw(c, oa);

        if (state == READY) drawBadge(c, ready() ? T_START : T_LOADING, ready());
        if (state == RINSE_WAIT) drawBadge(c, T_RINSE_BTN, true);
        if (state == DONE) drawBadge(c, T_AGAIN, true);
        c.restore();
    }

    private void drawCupAndPaw(Canvas c, float alpha) {
        float tau = (float) (2 * Math.PI);
        float lively = (state == RINSE) ? 1f : 0.15f;   // the cup only sloshes while rinsing
        float ang = 9f * lively * (float) Math.sin(tau * 3.2f * anim + 0.8f);
        float bob = 1.2f * lively * (float) Math.sin(tau * 3.2f * anim + 0.8f);
        spritePaint.setAlpha((int) (255 * Math.min(1f, alpha)));

        c.save();
        c.translate(cardX + (CUP_X + ovX) * sc, cardY + (CUP_Y + ovY + bob) * sc);
        c.rotate(ang);
        float k = sc * CUP_SCALE / 4f;           // the cup sprite has 4 pixels per art unit
        c.scale(k, k);
        c.drawBitmap(cupBmp, -26f * 4f, -52f * 4f, spritePaint);
        c.restore();

        c.save();
        c.translate(cardX + (PAW_X + ovX) * sc, cardY + (PAW_Y + ovY) * sc);
        c.scale(sc / 4f, sc / 4f);
        c.drawBitmap(pawBmp, 0f, 0f, spritePaint);
        c.restore();
    }

    private void drawBadge(Canvas c, String text, boolean active) {
        float pulse = 1f + (active ? 0.05f * (float) Math.sin(anim * 5) : 0f);
        float bw = Math.min(cardW * 0.84f, w * 0.9f) * pulse;
        float bh = cardH * 0.085f * pulse;
        float cx = cardX + cardW / 2f, cy = cardY + cardH * 0.90f;
        rf.set(cx - bw / 2f, cy - bh / 2f, cx + bw / 2f, cy + bh / 2f);
        fill.setColor(active ? 0xFFFF6FA5 : 0xFF9AA0B5);
        c.drawRoundRect(rf, bh / 2f, bh / 2f, fill);
        line.setColor(WHITE);
        line.setStrokeWidth(Math.max(3f, bh * 0.07f));
        c.drawRoundRect(rf, bh / 2f, bh / 2f, line);
        tp.setStyle(Paint.Style.FILL);
        tp.setColor(WHITE);
        float size = bh * 0.52f;
        tp.setTextSize(size);
        float tw = tp.measureText(text);
        if (tw > bw * 0.9f) size = size * bw * 0.9f / tw;
        tp.setTextSize(size);
        c.drawText(text, cx, cy + size * 0.35f, tp);
    }

    // ---- particles ----

    private void drawParticles(Canvas c) {
        for (int i = 0, n = parts.size(); i < n; i++) {
            P p = parts.get(i);
            if (p.type == 0) {
                float f = 1f - p.t / p.life;
                if (f <= 0f) continue;
                fill.setColor(p.color);
                fill.setAlpha((int) (255 * Math.min(1f, f * 1.6f)));
                c.drawCircle(p.x, p.y, p.size * (0.4f + 0.6f * f), fill);
            } else if (p.type == 3 || p.type == 4) {
                float f = 1f - p.t / p.life;
                if (f <= 0f) continue;
                fill.setColor(p.color);
                fill.setAlpha((int) (210 * Math.min(1f, f * 1.8f)));
                c.drawCircle(p.x, p.y, p.size * (p.type == 3 ? (1f + 0.35f * (1f - f)) : 1f), fill);
            } else {
                c.save();
                c.translate(p.x, p.y);
                c.rotate(p.rot);
                if (p.type == 1) drawFlower(c, p.size, p.color);
                else drawLeaf(c, p.size, p.color);
                c.restore();
            }
        }
        fill.setColor(WHITE);
    }

    private void drawFlower(Canvas c, float size, int color) {
        fill.setColor(color);
        for (int k = 0; k < 5; k++) {
            double a = k * 2 * Math.PI / 5;
            c.drawCircle((float) Math.cos(a) * size * 0.55f, (float) Math.sin(a) * size * 0.55f, size * 0.45f, fill);
        }
        fill.setColor(color == 0xFFFFD84D ? 0xFFFF9A52 : 0xFFFFD84D);
        c.drawCircle(0, 0, size * 0.3f, fill);
    }

    private void drawLeaf(Canvas c, float s, int color) {
        path.reset();
        path.moveTo(0, -s);
        path.quadTo(s * 0.9f, 0, 0, s);
        path.quadTo(-s * 0.9f, 0, 0, -s);
        fill.setColor(color);
        c.drawPath(path, fill);
        line.setColor(0x55000000);
        line.setStrokeWidth(Math.max(1f, s * 0.08f));
        c.drawLine(0, -s * 0.9f, 0, s * 0.9f, line);
    }

    // ---- HUD (timer, text, progress bar) ----

    private void drawText(Canvas c, String s, float x, float y, float size, int color) {
        tp.setTextSize(size);
        float maxW = Math.min(w * 0.94f, cardW * 1.08f);
        float tw = tp.measureText(s);
        if (tw > maxW) size = size * maxW / tw; // shrink long texts to fit
        tp.setTextSize(size);
        tp.setStyle(Paint.Style.STROKE);
        tp.setStrokeWidth(size * 0.16f);
        tp.setColor(WHITE);
        c.drawText(s, x, y, tp);
        tp.setStyle(Paint.Style.FILL);
        tp.setColor(color);
        c.drawText(s, x, y, tp);
    }

    private String mmss(float remaining) {
        int secs = (int) Math.ceil(remaining);
        if (secs < 0) secs = 0;
        int m = secs / 60, s = secs % 60;
        return m + ":" + (s < 10 ? "0" : "") + s;
    }

    private void drawHud(Canvas c) {
        float big = Math.min(cardH * 0.095f, cardW * 0.19f);
        float small = big * (state == BRUSH ? 0.5f : 0.36f);
        int ink = 0xFF3A3F7A;
        float cx = w / 2f;
        String main, sub;
        float total = 0;
        switch (state) {
            case BRUSH:
                main = mmss(BRUSH_SEC - phaseT);
                sub = T_STEPS[stepIndex()];
                total = BRUSH_SEC;
                break;
            case RINSE:
                main = mmss(RINSE_SEC - phaseT);
                sub = T_RINSE;
                total = RINSE_SEC;
                break;
            case CELEB1:
            case RINSE_WAIT:
                main = T_PRAISE;
                sub = T_RINSE_NEXT;
                break;
            case CELEB2:
            case DONE:
                main = T_PRAISE;
                sub = T_DONE_SUB;
                break;
            default:
                main = T_TITLE;
                sub = T_SUB;
        }
        drawText(c, main, cx, cardY + 0.100f * cardH, big, ink);
        drawText(c, sub, cx, cardY + 0.152f * cardH, small, 0xFFE0508A);

        if (total > 0) {
            float bw = Math.min(cardW * 0.7f, 900 * u);
            float bh = Math.max(8f, cardH * 0.018f);
            float by = cardY + 0.172f * cardH;
            rf.set(cx - bw / 2, by, cx + bw / 2, by + bh);
            fill.setColor(0x88FFFFFF);
            c.drawRoundRect(rf, bh / 2, bh / 2, fill);
            float f = Math.max(0f, Math.min(1f, phaseT / total));
            if (f > 0.01f) {
                rf.set(cx - bw / 2, by, cx - bw / 2 + bw * f, by + bh);
                fill.setColor(state == BRUSH ? 0xFF4CD08A : LIQUID);
                c.drawRoundRect(rf, bh / 2, bh / 2, fill);
            }
        }

        if (state != READY) { // little grown-up "stop" button (long press)
            float r = Math.min(w, h) * 0.035f;
            float bx = w - r * 1.8f, by = r * 1.8f;
            fill.setColor(0x33000000);
            c.drawCircle(bx, by, r, fill);
            line.setColor(0x99FFFFFF);
            line.setStrokeWidth(r * 0.22f);
            c.drawLine(bx - r * 0.4f, by - r * 0.4f, bx + r * 0.4f, by + r * 0.4f, line);
            c.drawLine(bx - r * 0.4f, by + r * 0.4f, bx + r * 0.4f, by - r * 0.4f, line);
        }
    }
}
