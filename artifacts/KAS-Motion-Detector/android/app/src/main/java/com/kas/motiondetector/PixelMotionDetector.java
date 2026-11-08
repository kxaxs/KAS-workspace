package com.kas.motiondetector;

import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.graphics.YuvImage;
import android.util.Log;

import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageProxy;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;

/**
 * Классический детектор движения: сравнение Y-плоскости (яркость) двух кадров.
 * Дополнительно конвертирует кадр в JPEG для превью в WebView (один владелец камеры — сервис).
 */
public class PixelMotionDetector implements ImageAnalysis.Analyzer {

    private static final String TAG = "PixelMotion";
    /** Минимальная яркостная разница пикселя, считаемая изменением (днём) */
    private static final int PIXEL_DELTA = 20;
    /** На тёмных кадрах шум матрицы даёт ложные срабатывания — поднимаем порог */
    private static final int PIXEL_DELTA_DARK = 45;
    private static final int DARK_LUMA = 35;

    public interface OnMotion {
        void onMotion(float score, float changedFraction);
    }

    public interface OnFrame {
        void onFrame(byte[] jpeg);
    }

    private final OnMotion callback;
    private final OnFrame frameCallback; // может быть null

    private byte[] prevY = null;
    private int prevStride = 0;
    private int prevW = 0;
    private int prevH = 0;

    /**
     * Порог доли изменённых пикселей.
     * sensitivity 1  -> 0.30 (нужно много движения)
     * sensitivity 100-> 0.01 (реагирует на мелочи)
     */
    private float threshold;
    /** Пауза между срабатываниями одного и того же потока анализа */
    private long lastFireAt = 0L;
    private static final long FIRE_COOLDOWN_MS = 400L;

    /** Троттлинг кадров превью */
    private long lastFrameAt = 0L;
    private static final long FRAME_INTERVAL_MS = 400L;

    public PixelMotionDetector(int sensitivity, OnMotion callback) {
        this(sensitivity, callback, null);
    }

    public PixelMotionDetector(int sensitivity, OnMotion callback, OnFrame frameCallback) {
        this.callback = callback;
        this.frameCallback = frameCallback;
        setSensitivity(sensitivity);
    }

    public void setSensitivity(int sensitivity) {
        int s = Math.max(1, Math.min(100, sensitivity));
        this.threshold = 0.30f - (0.29f * (s - 1) / 99f);
    }

    public void reset() {
        prevY = null;
        lastFireAt = 0L;
    }

    @Override
    public void analyze(ImageProxy image) {
        try {
            ByteBuffer buffer = image.getPlanes()[0].getBuffer();
            int stride = image.getPlanes()[0].getRowStride();
            int w = image.getWidth();
            int h = image.getHeight();

            int size = stride * h;
            byte[] cur = new byte[size];
            buffer.get(cur, 0, Math.min(size, buffer.remaining()));

            // Превью в WebView: JPEG не чаще FRAME_INTERVAL_MS, с учётом поворота сенсора
            if (frameCallback != null) {
                long now = System.currentTimeMillis();
                if (now - lastFrameAt >= FRAME_INTERVAL_MS) {
                    lastFrameAt = now;
                    try {
                        byte[] jpeg = toJpeg(image, image.getImageInfo().getRotationDegrees());
                        if (jpeg != null) frameCallback.onFrame(jpeg);
                    } catch (Exception e) {
                        Log.w(TAG, "preview frame failed: " + e.getMessage());
                    }
                }
            }

            if (prevY == null) {
                prevY = cur;
                prevStride = stride;
                prevW = w;
                prevH = h;
                return;
            }

            // Размер кадра мог измениться (поворот) — сбрасываем базовый кадр
            if (prevStride != stride || prevW != w || prevH != h || prevY.length != cur.length) {
                prevY = cur;
                prevStride = stride;
                prevW = w;
                prevH = h;
                return;
            }

            // Порог дельты зависит от освещения: в темноте шум выше — порог выше
            // (оцениваем по предыдущему кадру, он уже нормализован)
            long pl = 0L;
            int pn = 0;
            for (int y = 0; y < h; y += 8) {
                for (int x = 0; x < w; x += 8) {
                    pl += prevY[y * stride + x] & 0xFF;
                    pn++;
                }
            }
            int prevAvg = pn > 0 ? (int) (pl / pn) : 128;
            int deltaThreshold = prevAvg < DARK_LUMA ? PIXEL_DELTA_DARK : PIXEL_DELTA;

            long sumDiff = 0L;
            int changed = 0;
            int compared = 0;
            long lumaSum = 0L;

            // Шахматная выборка: каждый второй пиксель по X и Y — 4x быстрее при той же точности
            for (int y = 0; y < h; y += 2) {
                int row = y * stride;
                for (int x = 0; x < w; x += 2) {
                    int idx = row + x;
                    if (idx >= cur.length) break;
                    int c = cur[idx] & 0xFF;
                    int p = prevY[idx] & 0xFF;
                    lumaSum += c;
                    compared++;
                    int d = Math.abs(c - p);
                    if (d > deltaThreshold) {
                        changed++;
                        sumDiff += d;
                    }
                }
            }
            prevY = cur;

            if (compared == 0) return;

            // Тёмный кадр (закрытая камера/темнота) — шум матрицы даёт ложные дельты.
            // Требуем и среднюю яркость, и повышенный порог уже применён.
            int avgLuma = (int) (lumaSum / compared);
            if (avgLuma < DARK_LUMA) {
                Log.d(TAG, "Dark frame (luma=" + avgLuma + ") — motion ignored");
                return;
            }

            float fraction = (float) changed / (float) compared;
            if (fraction < threshold) return;

            long now = System.currentTimeMillis();
            if (now - lastFireAt < FIRE_COOLDOWN_MS) return;
            lastFireAt = now;

            // Нормируем долю к [0..1]: fraction == threshold -> 0, fraction == 0.5 -> 1
            float score = Math.min(1f, (fraction - threshold) / Math.max(0.001f, 0.5f - threshold));
            Log.d(TAG, "Motion fraction=" + fraction + " score=" + score);
            if (callback != null) callback.onMotion(score, fraction);

        } catch (Exception e) {
            Log.e(TAG, "analyze failed", e);
        } finally {
            image.close();
        }
    }

    /** YUV_420_888 -> NV21 -> JPEG, с поворотом по rotationDegrees (портрет телефона) */
    private byte[] toJpeg(ImageProxy image, int rotation) {
        int w = image.getWidth();
        int h = image.getHeight();
        int ySize = w * h;
        byte[] nv21 = new byte[ySize + 2 * (w / 2) * (h / 2)];

        ImageProxy.PlaneProxy[] pl = image.getPlanes();

        // Y
        ByteBuffer yB = pl[0].getBuffer();
        int yRow = pl[0].getRowStride();
        int yPs = pl[0].getPixelStride();
        int pos = 0;
        if (yPs == 1 && yRow == w) {
            yB.position(0);
            yB.get(nv21, 0, ySize);
            pos = ySize;
        } else {
            for (int row = 0; row < h; row++) {
                int base = row * yRow;
                for (int col = 0; col < w; col++) {
                    nv21[pos++] = yB.get(base + col * yPs);
                }
            }
        }

        // VU-чередование для NV21
        if (pl.length >= 3) {
            ByteBuffer uB = pl[1].getBuffer();
            ByteBuffer vB = pl[2].getBuffer();
            int uRow = pl[1].getRowStride();
            int uPs = pl[1].getPixelStride();
            int vRow = pl[2].getRowStride();
            int vPs = pl[2].getPixelStride();
            for (int row = 0; row < h / 2; row++) {
                int ub = row * uRow;
                int vb = row * vRow;
                for (int col = 0; col < w / 2; col++) {
                    nv21[pos++] = vB.get(vb + col * vPs);
                    nv21[pos++] = uB.get(ub + col * uPs);
                }
            }
        }

        YuvImage yuv = new YuvImage(nv21, ImageFormat.NV21, w, h, null);
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        yuv.compressToJpeg(new Rect(0, 0, w, h), 45, bos);

        if (rotation == 0) return bos.toByteArray();

        // Поворот JPEG под ориентацию телефона
        try {
            android.graphics.Bitmap bmp = android.graphics.BitmapFactory.decodeByteArray(bos.toByteArray(), 0, bos.size());
            if (bmp == null) return bos.toByteArray();
            android.graphics.Matrix m = new android.graphics.Matrix();
            m.postRotate(rotation);
            android.graphics.Bitmap rotated = android.graphics.Bitmap.createBitmap(bmp, 0, 0, bmp.getWidth(), bmp.getHeight(), m, true);
            if (rotated != bmp) bmp.recycle();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            rotated.compress(android.graphics.Bitmap.CompressFormat.JPEG, 45, out);
            rotated.recycle();
            return out.toByteArray();
        } catch (Exception e) {
            return bos.toByteArray();
        }
    }
}
