package com.cyberai.guardian;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;

import java.io.ByteArrayInputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Random;

/**
 * CYBERAI Guardian live avatar.
 *
 * A premium Canvas-drawn face that:
 *   - breathes and sways when idle
 *   - blinks on a human rhythm
 *   - lip-syncs to the amplitude of the agent's spoken answer
 *   - exposes an "approval required" state through its status ring
 *
 * Implementation follows design/DAVINCI_DESIGN_SPEC.md (maroon + champagne palette).
 */
public class AvatarView extends View {

    public static final int STATE_IDLE = 0;
    public static final int STATE_LISTENING = 1;
    public static final int STATE_SPEAKING = 2;
    public static final int STATE_THINKING = 3;
    public static final int STATE_APPROVAL = 4;

    private static final int APP_BG = 0xFF0A0710;
    private static final int PANEL_BG = 0xFF120C1A;
    private static final int CARD_BG_HI = 0xFF22162E;
    private static final int BORDER_HI = 0xFF4A2C57;

    private static final int MAROON_DEEP = 0xFF3B0A1C;
    private static final int MAROON_MID = 0xFF6B0F2A;
    private static final int MAROON_BRIGHT = 0xFFA31338;
    private static final int MAROON_GLOW = 0xFFE23B5E;

    private static final int CHAMPAGNE = 0xFFE8CFA0;
    private static final int ROSE_GOLD = 0xFFD9A08C;
    private static final int STEEL = 0xFF8FA3B8;
    private static final int TEXT_PRIMARY = 0xFFF5EEF6;
    private static final int TEXT_SECONDARY = 0xFFC3B2C9;
    private static final int TEXT_TERTIARY = 0xFF8A7A92;
    private static final int WARNING = 0xFFE8A33D;
    private static final int SUCCESS = 0xFF35C08A;

    private static final int AV_SKIN = 0xFFE8C3AE;
    private static final int AV_SKIN_SHADOW = 0xFFC99787;
    private static final int AV_IRIS = 0xFF5B1E3C;
    private static final int AV_IRIS_RIM = 0xFFE23B5E;
    private static final int AV_PUPIL = 0xFF140A12;
    private static final int AV_HAIR = 0xFF241229;
    private static final int AV_LIP = 0xFF8E2740;
    private static final int AV_LIP_DARK = 0xFF5C1526;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Random random = new Random();
    private final float density;

    private int state = STATE_IDLE;
    private float amplitude = 0f;
    private float smoothed = 0f;

    private long startMs = SystemClock.uptimeMillis();
    private long lastBlink = 0;
    private long nextBlinkAt = 0;
    private long blinkStart = -1;
    private float blink = 1f; // 1 open, 0 closed

    private float gazeX = 0f;
    private float gazeY = 0f;
    private long nextGazeAt = 0;
    private float targetGazeX = 0f;
    private float targetGazeY = 0f;

    private AudioTrack track;
    private Thread audioThread;
    private float[] envelope = new float[0];
    private long playStartMs;
    private static final int ENVELOPE_STEP_MS = 50;

    public AvatarView(Context context) {
        this(context, null);
    }

    public AvatarView(Context context, AttributeSet attrs) {
        super(context, attrs);
        density = getResources().getDisplayMetrics().density;
        textPaint.setTypeface(android.graphics.Typeface.create("monospace",
                android.graphics.Typeface.NORMAL));
        nextBlinkAt = startMs + 2600 + random.nextInt(2600);
        setLayerType(LAYER_TYPE_SOFTWARE, null);
    }

    // ------------------------------------------------------------- public API
    public void setSpeaking(boolean on) {
        setState(on ? STATE_SPEAKING : STATE_IDLE);
    }

    public void setState(int s) {
        this.state = s;
        invalidate();
    }

    public int getState() {
        return state;
    }

    /** Plays a 16-bit mono PCM WAV and drives the mouth from its amplitude. */
    public void speak(byte[] wavBytes, int sampleRate) {
        release();
        final byte[] pcm = extractPcm(wavBytes);
        if (pcm == null || pcm.length == 0) return;
        envelope = buildEnvelope(pcm, sampleRate);
        setState(STATE_SPEAKING);
        final int bytes = pcm.length;
        final int bufferSize = Math.max(bytes, 4096);
        final long durationMs = Math.max(1L, (long) (pcm.length / 2.0) * 1000L
                / Math.max(8000, sampleRate));

        // Audio output is best effort: headless emulators and devices with no
        // audio route can refuse to play, and the avatar must still animate.
        AudioTrack t = null;
        try {
            t = new AudioTrack(
                    new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build(),
                    new AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build(),
                    bufferSize,
                    AudioTrack.MODE_STATIC,
                    AudioManager.AUDIO_SESSION_ID_GENERATE);
            t.write(pcm, 0, bytes);
            t.setVolume(1f);
            t.play();
            track = t;
        } catch (Exception e) {
            if (t != null) {
                try { t.release(); } catch (Exception ignored) { }
            }
            track = null;
        }

        playStartMs = SystemClock.uptimeMillis();
        audioThread = new Thread(() -> {
            // Wall-clock driven so lip-sync works even with no audio backend.
            while (true) {
                long elapsed = SystemClock.uptimeMillis() - playStartMs;
                if (elapsed >= durationMs) break;
                int idx = (int) (elapsed / ENVELOPE_STEP_MS);
                amplitude = (idx >= 0 && idx < envelope.length) ? envelope[idx] : 0f;
                try {
                    Thread.sleep(16);
                } catch (InterruptedException e) {
                    break;
                }
            }
            amplitude = 0f;
            release();
            setState(STATE_IDLE);
        });
        audioThread.start();
    }

    public void release() {
        AudioTrack t = track;
        track = null;
        if (t != null) {
            try {
                if (t.getState() == AudioTrack.STATE_INITIALIZED) t.stop();
            } catch (IllegalStateException ignored) {
                // already stopped
            }
            t.release();
        }
        amplitude = 0f;
        smoothed = 0f;
    }

    /**
     * Build a per-frame loudness envelope from 16-bit mono PCM.
     * One frame per {@link #ENVELOPE_STEP_MS} milliseconds; values are 0..1.
     */
    private static float[] buildEnvelope(byte[] pcm, int sampleRate) {
        int rate = (sampleRate > 0) ? sampleRate : 22050;
        int bytesPerStep = rate * ENVELOPE_STEP_MS / 1000 * 2;
        if (bytesPerStep < 2) bytesPerStep = 2;
        int frames = Math.max(1, pcm.length / bytesPerStep);
        float[] env = new float[frames];
        ByteBuffer bb = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN);
        for (int f = 0; f < frames; f++) {
            int start = f * bytesPerStep;
            int end = Math.min(pcm.length, start + bytesPerStep);
            int peak = 0;
            for (int i = start; i + 1 < end; i += 2) {
                int s = bb.getShort(i) & 0xFFFF;
                if (s > 32767) s -= 65536;
                int a = Math.abs(s);
                if (a > peak) peak = a;
            }
            env[f] = Math.min(1f, peak / 12000f);
        }
        return env;
    }

    /** Pull the PCM payload out of a RIFF/WAVE container. */
    private static byte[] extractPcm(byte[] wav) {
        if (wav == null || wav.length < 44) return null;
        ByteBuffer bb = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN);
        int pos = 12;
        while (pos + 8 <= wav.length) {
            int id = bb.getInt(pos);
            int size = bb.getInt(pos + 4);
            int dataStart = pos + 8;
            if (id == 0x61746164) { // "data"
                if (dataStart + size > wav.length) size = wav.length - dataStart;
                byte[] out = new byte[size];
                System.arraycopy(wav, dataStart, out, 0, size);
                return out;
            }
            pos = dataStart + size + (size % 2);
        }
        return null;
    }

    // ------------------------------------------------------------------ draw
    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float d = density;
        float size = Math.min(getWidth(), getHeight());
        float scale = size / (280f * d);
        canvas.save();
        canvas.scale(scale, scale);
        float w = getWidth() / scale;
        float h = getHeight() / scale;
        // center the 280dp design box
        canvas.translate((w - 280f) / 2f, (h - 280f) / 2f);

        float t = (SystemClock.uptimeMillis() - startMs) / 1000f;
        smoothed = smoothed * 0.65f + amplitude * 0.35f;
        updateBlink();
        updateGaze();

        canvas.drawColor(APP_BG);

        float breathe = 1f + (float) Math.sin(t * 1.6f) * 0.012f;
        float sway = (float) Math.sin(t * 0.7f) * 2.2f * d;
        float bob = state == STATE_SPEAKING ? (float) Math.sin(t * 6f) * 1.8f * d : 0f;

        drawGlow(canvas, t);
        drawStatusRing(canvas, t);
        drawFigure(canvas, t, breathe, sway, bob);
        drawCaption(canvas, t);

        canvas.restore();
        postInvalidateOnAnimation();
    }

    private void drawGlow(Canvas canvas, float t) {
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(new RadialGradient(140f * density, 128f * density, 118f * density,
                new int[]{0x8AA31338, 0x00A31338}, null, Shader.TileMode.CLAMP));
        canvas.drawCircle(140f * density, 128f * density, 118f * density, paint);
        paint.setShader(null);

        // scanlines inside the glow
        paint.setColor(0x0FFFFFFF);
        paint.setStrokeWidth(1f * density);
        for (float y = 10; y < 250; y += 6) {
            canvas.drawLine(30f * density, y * density, 250f * density, y * density, paint);
        }
    }

    private void drawStatusRing(Canvas canvas, float t) {
        float d = density;
        int color;
        switch (state) {
            case STATE_SPEAKING: color = MAROON_GLOW; break;
            case STATE_LISTENING: color = SUCCESS; break;
            case STATE_THINKING: color = STEEL; break;
            case STATE_APPROVAL: color = WARNING; break;
            default: color = MAROON_BRIGHT; break;
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(3f * d);
        paint.setColor(color);
        canvas.drawCircle(140f * d, 140f * d, 122f * d, paint);

        if (state == STATE_THINKING) {
            paint.setColor(CHAMPAGNE);
            paint.setStrokeWidth(3.5f * d);
            RectF arc = new RectF(18f * d, 18f * d, 262f * d, 262f * d);
            canvas.drawArc(arc, t * 90f, 40f, true, paint);
        } else if (state == STATE_LISTENING || state == STATE_APPROVAL) {
            float period = state == STATE_APPROVAL ? 1.6f : 1.4f;
            float k = (t % period) / period;
            paint.setColor(withAlpha(color, (int) (120 * (1 - k))));
            paint.setStrokeWidth(2.5f * d);
            canvas.drawCircle(140f * d, 140f * d, (122f + 14f * k) * d, paint);
        }
        paint.setStyle(Paint.Style.FILL);
    }

    private void drawFigure(Canvas canvas, float t, float breathe, float sway, float bob) {
        float d = density;
        float cx = 140f * d + sway;
        float cy = 132f * d + bob;

        // shoulders
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(CARD_BG_HI);
        Path shoulders = new Path();
        shoulders.moveTo(28f * d, 280f * d);
        shoulders.cubicTo(40f * d, 248f * d, 92f * d, 236f * d, 140f * d, 236f * d);
        shoulders.cubicTo(188f * d, 236f * d, 240f * d, 248f * d, 252f * d, 280f * d);
        shoulders.close();
        canvas.drawPath(shoulders, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(3f * d);
        paint.setColor(MAROON_MID);
        Path collar = new Path();
        collar.moveTo(104f * d, 240f * d);
        collar.cubicTo(120f * d, 262f * d, 160f * d, 262f * d, 176f * d, 240f * d);
        canvas.drawPath(collar, paint);
        paint.setStyle(Paint.Style.FILL);

        // neck
        paint.setColor(AV_SKIN_SHADOW);
        canvas.drawRect(cx - 22f * d, cy + 62f * d, cx + 22f * d, cy + 118f * d, paint);

        // head
        paint.setColor(AV_SKIN);
        canvas.save();
        canvas.scale(breathe, breathe, cx, cy);
        canvas.drawOval(new RectF(cx - 82f * d, cy - 94f * d, cx + 82f * d, cy + 94f * d), paint);

        // jaw taper
        Path jaw = new Path();
        jaw.moveTo(cx - 78f * d, cy + 18f * d);
        jaw.cubicTo(cx - 74f * d, cy + 74f * d, cx - 40f * d, cy + 104f * d, cx, cy + 104f * d);
        jaw.cubicTo(cx + 40f * d, cy + 104f * d, cx + 74f * d, cy + 74f * d, cx + 78f * d, cy + 18f * d);
        canvas.drawPath(jaw, paint);

        // ears
        canvas.drawOval(new RectF(cx - 92f * d, cy - 14f * d, cx - 72f * d, cy + 18f * d), paint);
        canvas.drawOval(new RectF(cx + 72f * d, cy - 14f * d, cx + 92f * d, cy + 18f * d), paint);

        // hair
        paint.setColor(AV_HAIR);
        Path hair = new Path();
        hair.moveTo(cx - 84f * d, cy - 20f * d);
        hair.cubicTo(cx - 86f * d, cy - 108f * d, cx + 86f * d, cy - 108f * d, cx + 84f * d, cy - 20f * d);
        hair.cubicTo(cx + 66f * d, cy - 58f * d, cx - 66f * d, cy - 58f * d, cx - 84f * d, cy - 20f * d);
        canvas.drawPath(hair, paint);

        // hair sheen
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(6f * d);
        paint.setColor(withAlpha(CHAMPAGNE, 46));
        RectF sheen = new RectF(cx - 72f * d, cy - 92f * d, cx + 20f * d, cy - 20f * d);
        canvas.drawArc(sheen, 200f, 90f, false, paint);
        paint.setStyle(Paint.Style.FILL);

        // rim light (upper-left)
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(3f * d);
        paint.setColor(withAlpha(CHAMPAGNE, 180));
        RectF rim = new RectF(cx - 82f * d, cy - 94f * d, cx + 82f * d, cy + 94f * d);
        canvas.drawArc(rim, 150f, 90f, false, paint);
        paint.setStyle(Paint.Style.FILL);

        // brows
        float browLift = state == STATE_SPEAKING ? -1f * d : 0f;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(3.4f * d);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setColor(AV_HAIR);
        Path browL = new Path();
        browL.moveTo(cx - 52f * d, cy - 24f * d + browLift);
        browL.quadTo(cx - 36f * d, cy - 30f * d + browLift, cx - 20f * d, cy - 25f * d + browLift);
        canvas.drawPath(browL, paint);
        Path browR = new Path();
        browR.moveTo(cx + 20f * d, cy - 25f * d + browLift);
        browR.quadTo(cx + 36f * d, cy - 30f * d + browLift, cx + 52f * d, cy - 24f * d + browLift);
        canvas.drawPath(browR, paint);
        paint.setStyle(Paint.Style.FILL);

        // eyes
        drawEye(canvas, cx - 36f * d, cy, d);
        drawEye(canvas, cx + 36f * d, cy, d);

        // nose
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2f * d);
        paint.setColor(AV_SKIN_SHADOW);
        Path nose = new Path();
        nose.moveTo(cx + 2f * d, cy + 6f * d);
        nose.cubicTo(cx + 8f * d, cy + 24f * d, cx + 5f * d, cy + 34f * d, cx - 6f * d, cy + 36f * d);
        canvas.drawPath(nose, paint);
        paint.setStyle(Paint.Style.FILL);

        // mouth
        float mh = 4f * d + smoothed * 20f * d;
        float mw = 46f * d;
        float my = cy + 60f * d;
        paint.setColor(AV_LIP_DARK);
        canvas.drawRoundRect(new RectF(cx - mw / 2, my - mh / 2, cx + mw / 2, my + mh / 2),
                mh / 2, mh / 2, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.6f * d);
        paint.setColor(AV_LIP);
        RectF mouth = new RectF(cx - mw / 2, my - mh / 2, cx + mw / 2, my + mh / 2);
        canvas.drawArc(mouth, 0f, 180f, false, paint);
        canvas.drawArc(mouth, 180f, 180f, false, paint);
        paint.setStyle(Paint.Style.FILL);

        canvas.restore();
    }

    private void drawEye(Canvas canvas, float ex, float ey, float d) {
        float h = 9.5f * d * blink;
        paint.setColor(0xFFF7F1F4);
        canvas.drawOval(new RectF(ex - 17f * d, ey - h, ex + 17f * d, ey + h), paint);

        float irisX = ex + gazeX * 6f * d;
        float irisY = ey + gazeY * 4f * d;
        paint.setColor(AV_IRIS);
        canvas.drawCircle(irisX, irisY, 8.4f * d, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.6f * d);
        paint.setColor(AV_IRIS_RIM);
        canvas.drawCircle(irisX, irisY, 8.4f * d, paint);
        paint.setStyle(Paint.Style.FILL);

        paint.setColor(AV_PUPIL);
        canvas.drawCircle(irisX, irisY, 3.6f * d, paint);
        paint.setColor(0xE8FFFFFF);
        canvas.drawCircle(irisX - 3f * d, irisY - 3f * d, 2.2f * d, paint);

        // eyelid closes over the eye
        if (blink < 1f) {
            paint.setColor(AV_SKIN);
            canvas.drawOval(new RectF(ex - 18f * d, ey - 12f * d, ex + 18f * d, ey + 1f * d), paint);
        }
    }

    private void drawCaption(Canvas canvas, float t) {
        float d = density;
        String label;
        int color;
        switch (state) {
            case STATE_SPEAKING: label = "SPEAKING"; color = MAROON_GLOW; break;
            case STATE_LISTENING: label = "LISTENING"; color = SUCCESS; break;
            case STATE_THINKING: label = "THINKING"; color = STEEL; break;
            case STATE_APPROVAL: label = "APPROVAL REQUIRED"; color = WARNING; break;
            default: label = "LIVE AVATAR · READY"; color = CHAMPAGNE; break;
        }
        textPaint.setTextSize(11f * d);
        textPaint.setColor(color);
        textPaint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText(label, 140f * d, 274f * d, textPaint);
    }

    // ------------------------------------------------------------ animation
    private void updateBlink() {
        long now = SystemClock.uptimeMillis();
        if (blinkStart >= 0) {
            long elapsed = now - blinkStart;
            if (elapsed < 120) {
                blink = 1f - (elapsed / 120f);
            } else if (elapsed < 180) {
                blink = (elapsed - 120) / 60f;
            } else {
                blink = 1f;
                blinkStart = -1;
                nextBlinkAt = now + 2600 + random.nextInt(2600);
            }
        } else if (now >= nextBlinkAt) {
            blinkStart = now;
        }
    }

    private void updateGaze() {
        long now = SystemClock.uptimeMillis();
        if (now >= nextGazeAt) {
            targetGazeX = random.nextFloat() * 2f - 1f;
            targetGazeY = random.nextFloat() * 2f - 1f;
            nextGazeAt = now + 420;
        }
        gazeX += (targetGazeX - gazeX) * 0.25f;
        gazeY += (targetGazeY - gazeY) * 0.25f;
    }

    private static int withAlpha(int color, int alpha) {
        return (alpha << 24) | (color & 0x00FFFFFF);
    }
}
