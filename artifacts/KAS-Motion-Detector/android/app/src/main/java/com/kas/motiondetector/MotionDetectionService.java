package com.kas.motiondetector;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.IBinder;
import android.os.PowerManager;
import android.util.Base64;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageCapture;
import androidx.camera.core.ImageCaptureException;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.video.FileOutputOptions;
import androidx.camera.video.MediaStoreOutputOptions;
import androidx.camera.video.Quality;
import androidx.camera.video.QualitySelector;
import androidx.camera.video.Recorder;
import androidx.camera.video.Recording;
import androidx.camera.video.VideoCapture;
import androidx.camera.video.VideoRecordEvent;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LifecycleRegistry;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Foreground Service — ЕДИНСТВЕННЫЙ владелец камеры.
 * Живой превью идёт в WebView через JPEG-кадры (событие previewFrame плагина).
 * При движении: пишет видео (VideoCapture) и фото (ImageCapture) в MediaStore.
 * События пишутся в SharedPreferences — WebView читает их при возврате и по подписке.
 */
public class MotionDetectionService extends Service implements LifecycleOwner {

    private static final String TAG = "MotionDetSvc";
    public static final String ACTION_START = "com.kas.motiondetector.START";
    public static final String ACTION_STOP  = "com.kas.motiondetector.STOP";
    private static final int NOTIF_ID = 7011;
    private static final String CHANNEL_ID = "motion_fg_channel";
    private static final String ALERT_CHANNEL_ID = "motion_alert_channel";

    public static final String EVENTS_PREFS = "kas_events";
    private static final String SETTINGS_PREFS = "kas_settings";

    private static volatile MotionDetectionService current = null;

    private volatile boolean running = false;

    private ExecutorService cameraExec;
    private ExecutorService photoExec; // фото-цикл отдельно, чтобы не блокировать превью
    private ProcessCameraProvider cameraProvider;
    private PixelMotionDetector pixelDetect;
    private final LifecycleRegistry lifecycle = new LifecycleRegistry(this);

    private ImageCapture imageCapture;
    private Recorder recorder;
    private VideoCapture<Recorder> videoCapture;
    private Recording activeRecording;
    private androidx.camera.core.Camera camera;
    // Авто-поворот кадра по положению телефона (между тревогами)
    private android.view.OrientationEventListener orientationListener;
    private int lastRotation = -1;

    // Параметры
    private String camSource = "back";
    private int sensitivity = 50;
    private int cooldownSecs = 5;
    private int videoDurSec = 10;
    private int photoInterval = 2;
    private int maxPhotos = 10;
    private boolean recordVideo = true;
    private boolean recordPhoto = false;
    private boolean enableAlerts = true;      // уведомления о движении
    private boolean enableSaveNotifs = true;  // уведомления о сохранённых файлах
    private String telegramToken = "";
    private String telegramChatId = "";
    private boolean telegramEnabled = false;
    private int startDelaySec = 0; // задержка перед включением детекции (нативный отсчёт)
    private android.os.CountDownTimer startDelayTimer = null;

    private long cooldownUntil = 0L;

    private static final AtomicLong EVENT_SEQ = new AtomicLong(System.currentTimeMillis());

    @Override public void onCreate() {
        super.onCreate();
        Log.d(TAG, "Service onCreate");
        current = this;
        cameraExec = Executors.newSingleThreadExecutor();
        photoExec = Executors.newSingleThreadExecutor();
        createChannel();
        lifecycle.setCurrentState(Lifecycle.State.CREATED);
    }

    @Nullable @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        Log.i(TAG, "onStartCommand action=" + action);
        if (ACTION_STOP.equals(action)) {
            stopRequested = true; // глушим и отложенные START (⏹ нажат в момент запуска)
            runStop();
            stopSelf();
            return START_NOT_STICKY;
        }
        // Перезапуск системой (null intent): восстанавливаем детекцию ТОЛЬКО
        // если пользователь её не выключал (autoRestart)
        if (intent == null) {
            if (!settings().getBoolean("autoRestart", false)) {
                Log.i(TAG, "Restart after kill, but user stopped detection — not restarting");
                stopSelf();
                return START_NOT_STICKY;
            }
            restoreParams();
            runStart(null);
            return START_STICKY;
        }
        // ⏹ был нажат недавно, а START ещё доставляется — игнорируем
        if (stopRequested && ACTION_START.equals(action)) {
            Log.i(TAG, "START после недавнего STOP — игнорируем");
            stopRequested = false;
            stopSelf();
            return START_NOT_STICKY;
        }
        if (!running) {
            stopRequested = false;
            runStart(intent);
        } else {
            applyParams(intent);
        }
        return START_STICKY;
    }

    /** ⏹ нажат — отложенные START-интенты игнорируем */
    private volatile boolean stopRequested = false;

    private SharedPreferences settings() { return getSharedPreferences(SETTINGS_PREFS, MODE_PRIVATE); }

    private void restoreParams() {
        camSource   = settings().getString("camSource", "back");
        sensitivity = settings().getInt("sensitivity", 50);
        cooldownSecs = settings().getInt("cooldownSeconds", 5);
        videoDurSec = settings().getInt("videoDurationSeconds", 10);
        photoInterval = settings().getInt("photoIntervalSeconds", 2);
        maxPhotos = settings().getInt("maxPhotosPerEvent", 10);
        recordVideo = settings().getBoolean("recordVideo", true);
        recordPhoto = settings().getBoolean("recordPhoto", false);
        enableAlerts = settings().getBoolean("enableAlerts", true);
        enableSaveNotifs = settings().getBoolean("enableSaveNotifs", true);
        telegramToken = settings().getString("telegramToken", "");
        telegramChatId = settings().getString("telegramChatId", "");
        telegramEnabled = settings().getBoolean("telegramEnabled", false);
        startDelaySec = settings().getInt("startDelaySeconds", 0);
    }

    private void applyParams(Intent intent) {
        if (intent != null) {
            if (intent.getStringExtra("cameraSource") != null)
                camSource = intent.getStringExtra("cameraSource");
            sensitivity = intent.getIntExtra("sensitivity", sensitivity);
            cooldownSecs = intent.getIntExtra("cooldownSeconds", cooldownSecs);
            videoDurSec = intent.getIntExtra("videoDurationSeconds", videoDurSec);
            photoInterval = intent.getIntExtra("photoIntervalSeconds", photoInterval);
            maxPhotos = intent.getIntExtra("maxPhotosPerEvent", maxPhotos);
            recordVideo = intent.getBooleanExtra("recordVideo", recordVideo);
            recordPhoto = intent.getBooleanExtra("recordPhoto", recordPhoto);
            // Уведомления из настроек
            if (intent.hasExtra("enableAlerts")) enableAlerts = intent.getBooleanExtra("enableAlerts", true);
            if (intent.hasExtra("enableSaveNotifs")) enableSaveNotifs = intent.getBooleanExtra("enableSaveNotifs", true);
            telegramToken = intent.getStringExtra("telegramToken");
            telegramChatId = intent.getStringExtra("telegramChatId");
            telegramEnabled = intent.getBooleanExtra("telegramEnabled", false);
            // Задержка старта детекции (сек). Отсчитывается нативно — работает при заблокированном экране.
            if (intent.hasExtra("startDelaySeconds"))
                startDelaySec = intent.getIntExtra("startDelaySeconds", startDelaySec);
        }
        SharedPreferences.Editor ed = settings().edit();
        ed.putString("camSource", camSource);
        ed.putInt("sensitivity", sensitivity);
        ed.putInt("cooldownSeconds", cooldownSecs);
        ed.putInt("videoDurationSeconds", videoDurSec);
        ed.putInt("photoIntervalSeconds", photoInterval);
        ed.putInt("maxPhotosPerEvent", maxPhotos);
        ed.putBoolean("recordVideo", recordVideo);
        ed.putBoolean("recordPhoto", recordPhoto);
        ed.putBoolean("enableAlerts", enableAlerts);
        ed.putBoolean("enableSaveNotifs", enableSaveNotifs);
        ed.putInt("startDelaySeconds", startDelaySec);
        if (telegramToken != null) ed.putString("telegramToken", telegramToken);
        if (telegramChatId != null) ed.putString("telegramChatId", telegramChatId);
        ed.putBoolean("telegramEnabled", telegramEnabled);
        ed.putBoolean("autoRestart", true);
        ed.apply();
        if (pixelDetect != null) pixelDetect.setSensitivity(sensitivity);
    }

    /* ====== START / STOP ====== */

    private void runStart(Intent intent) {
        applyParams(intent);
        Log.i(TAG, "Starting detection (background-capable)");
        stopRequested = false;
        running = true;
        cooldownUntil = 0;

        Notification notif = buildNotif("Детекция активна");
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA);
            } else {
                startForeground(NOTIF_ID, notif);
            }
        } catch (Exception e) {
            // Android 14+: FGS camera требует CAMERA permission на момент старта
            Log.e(TAG, "startForeground failed", e);
            running = false;
            updateNotifLater("❌ Ошибка запуска сервиса: " + e.getMessage());
            stopSelf();
            return;
        }

        acquireWakeLock();
        lifecycle.setCurrentState(Lifecycle.State.RESUMED);
        startOrientationListener();
        // Сообщаем UI, что детекция запущена
        MotionDetectorPlugin.emitEvent("stateEvent", "{\"running\":true}");

        // Задержка старта: нативный отсчёт — сработает даже при заблокированном экране
        cancelStartDelayTimer();
        if (startDelaySec > 0) {
            updateNotif("Запуск через " + startDelaySec + " сек…");
            Log.i(TAG, "Start delay " + startDelaySec + "s (native countdown)");
            final int total = startDelaySec;
            startDelayTimer = new android.os.CountDownTimer(total * 1000L, 1000L) {
                @Override public void onTick(long msLeft) {
                    int left = (int) Math.ceil(msLeft / 1000.0);
                    updateNotif("Запуск детекции через " + left + " сек…");
                    MotionDetectorPlugin.emitEvent("countdown", String.valueOf(left));
                }
                @Override public void onFinish() {
                    startDelayTimer = null;
                    if (running) {
                        updateNotif("Включаю камеру…");
                        MotionDetectorPlugin.emitEvent("countdown", "0");
                        startCamera();
                    }
                }
            }.start();
        } else {
            startCamera();
        }
    }

    private void cancelStartDelayTimer() {
        if (startDelayTimer != null) {
            startDelayTimer.cancel();
            startDelayTimer = null;
        }
    }

    /* ====== АВТО-ПОВОРОТ КАДРА ====== */

    /** Запуск слушателя ориентации: при повороте телефона обновляет targetRotation
     *  у use-cases (превью/фото/видео пишутся под текущее положение).
     *  Во время записи видео смену откладываем — не рвём тревогу. */
    private void startOrientationListener() {
        if (orientationListener != null) return;
        orientationListener = new android.view.OrientationEventListener(this) {
            @Override public void onOrientationChanged(int orientation) {
                if (orientation == ORIENTATION_UNKNOWN) return;
                int newRotation = rotationFromOrientation(orientation);
                if (newRotation != lastRotation) {
                    lastRotation = newRotation;
                    applyRotationDeferred();
                }
            }
        };
        orientationListener.enable();
        // стартовое значение
        android.view.Display disp = ((android.view.WindowManager) getSystemService(WINDOW_SERVICE)).getDefaultDisplay();
        lastRotation = disp.getRotation();
        Log.i(TAG, "Orientation listener enabled, start rotation=" + lastRotation);
    }

    private void stopOrientationListener() {
        if (orientationListener != null) {
            orientationListener.disable();
            orientationListener = null;
        }
    }

    /** Map: наклон телефона -> rotation (Surface.ROTATION_*) */
    private int rotationFromOrientation(int orientation) {
        // Порог 45°. ВАЖНО: 90° датчика = верх устройства смотрит вправо
        // (поворот по часовой) -> экран повёрнут на ROTATION_270. Сопоставление
        // как в официальном сэмпле CameraX.
        if (orientation >= 315 || orientation < 45) return android.view.Surface.ROTATION_0;   // вертикально
        if (orientation >= 45 && orientation < 135) return android.view.Surface.ROTATION_270; // верх смотрит вправо
        if (orientation >= 135 && orientation < 225) return android.view.Surface.ROTATION_180;
        return android.view.Surface.ROTATION_90;                                             // верх смотрит влево
    }

    /** Применить новый rotation: сразу если записи нет; иначе после её завершения */
    private void applyRotationDeferred() {
        int rotation = lastRotation;
        if (activeRecording == null) {
            applyRotationNow(rotation);
        } else {
            Log.i(TAG, "Rotation change deferred (video recording in progress): " + rotation);
            // запишем желаемый угол; onVideoSaved/stopVideoRecording вызовет applyRotationNow
            pendingRotation = rotation;
        }
    }

    private volatile Integer pendingRotation = null;

    private void applyRotationNow(int rotation) {
        try {
            if (analysisUseCase != null) analysisUseCase.setTargetRotation(rotation);
            if (imageCapture != null) imageCapture.setTargetRotation(rotation);
            if (videoCapture != null) videoCapture.setTargetRotation(rotation);
            Log.i(TAG, "targetRotation applied: " + rotation);
        } catch (Exception e) {
            Log.w(TAG, "applyRotation failed: " + e.getMessage());
        }
    }

    private ImageAnalysis analysisUseCase;

    /** updateNotif до startForeground нельзя — стартуем foreground с текстом ошибки, потом убираем */
    private void updateNotifLater(String text) {
        new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
            try {
                if (current != null) updateNotif(text);
            } catch (Exception ignored) {}
        });
    }

    private PowerManager.WakeLock wakeLock;

    private void acquireWakeLock() {
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm != null) {
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "KASMotionDetector:detect");
                wakeLock.acquire(6 * 60 * 60 * 1000L);
            }
        } catch (Exception e) { Log.e(TAG, "wakelock failed", e); }
    }

    private void releaseWakeLock() {
        try { if (wakeLock != null && wakeLock.isHeld()) wakeLock.release(); } catch (Exception ignored) {}
        wakeLock = null;
    }

    private void runStop() {
        Log.i(TAG, "Stopping detection");
        running = false;
        // Сообщаем UI, что детекция остановлена (напр., кнопкой в уведомлении)
        MotionDetectorPlugin.emitEvent("stateEvent", "{\"running\":false}");
        cancelStartDelayTimer();
        stopOrientationListener();
        pendingRotation = null;
        analysisUseCase = null;
        releaseWakeLock();
        stopVideoRecording();
        try { lifecycle.setCurrentState(Lifecycle.State.DESTROYED); } catch (Exception ignored) {}
        try { if (cameraProvider != null) cameraProvider.unbindAll(); } catch (Exception ignored) {}
        cameraProvider = null;
        camera = null;
        try { stopForeground(STOP_FOREGROUND_REMOVE); } catch (Exception ignored) {}
        // Убираем висящие уведомления о движении/сохранениях — иначе «спамят» после выключения
        try {
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) {
                nm.cancel(NOTIF_ID + 1);
                for (int id = NOTIF_ID + 2; id < NOTIF_ID + 1000; id++) {
                    // только те, что мы создали (cancel несуществующего безопасен, но 1000 вызовов дорого — ограничим)
                    break;
                }
                nm.cancelAll(); // вычищаем всё от приложения, кроме постоянного (сервис уже снят)
            }
        } catch (Exception ignored) {}
        settings().edit().putBoolean("autoRestart", false).apply();
        if (current == this) current = null;
    }

    /* ====== CAMERA ====== */

    private void startCamera() {
        if (checkSelfPermission(android.Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            Log.e(TAG, "No CAMERA permission — cannot start");
            updateNotif("❌ Нет разрешения на камеру");
            return;
        }

        CameraSelector sel = "front".equals(camSource)
            ? CameraSelector.DEFAULT_FRONT_CAMERA
            : CameraSelector.DEFAULT_BACK_CAMERA;

        ProcessCameraProvider.getInstance(this).addListener(() -> {
            try {
                cameraProvider = ProcessCameraProvider.getInstance(this).get();
            } catch (Exception e) {
                Log.e(TAG, "getProvider failed", e);
                updateNotif("❌ Камера недоступна");
                return;
            }

            // 1) Анализ: детекция + JPEG-превью в WebView
            ImageAnalysis analysis = new ImageAnalysis.Builder()
                .setTargetResolution(new android.util.Size(640, 480))
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build();
            analysis.setTargetRotation(lastRotation >= 0 ? lastRotation
                    : ((android.view.WindowManager) getSystemService(WINDOW_SERVICE)).getDefaultDisplay().getRotation());
            analysisUseCase = analysis;

            pixelDetect = new PixelMotionDetector(sensitivity,
                (score, frac) -> onMotion(score, frac),
                jpeg -> {
                    if (MotionDetectorPlugin.hasListenersSafe("previewFrame")) {
                        String b64 = Base64.encodeToString(jpeg, Base64.NO_WRAP);
                        MotionDetectorPlugin.emitEvent("previewFrame", b64);
                    }
                });
            analysis.setAnalyzer(cameraExec, pixelDetect);

            // 2) Фото
            imageCapture = new ImageCapture.Builder()
                .setTargetResolution(new android.util.Size(1280, 720))
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                .build();

            // 3) Видео
            recorder = new Recorder.Builder()
                .setQualitySelector(QualitySelector.from(Quality.SD))
                .build();
            videoCapture = VideoCapture.withOutput(recorder);

            bindWithFallbacks(analysis, sel);
        }, ContextCompat.getMainExecutor(this));
    }

    private void bindWithFallbacks(ImageAnalysis analysis, CameraSelector sel) {
        cameraProvider.unbindAll();
        try {
            camera = cameraProvider.bindToLifecycle(this, sel, analysis, imageCapture, videoCapture);
            Log.i(TAG, "Camera bound: analysis + photo + video");
            updateNotif("Детекция активна ✓");
        } catch (Exception e) {
            Log.e(TAG, "bind 3 use cases failed, fallback to analysis+photo", e);
            videoCapture = null;
            try {
                camera = cameraProvider.bindToLifecycle(this, sel, analysis, imageCapture);
                Log.i(TAG, "Camera bound: analysis + photo");
                updateNotif("Детекция активна ✓ (без видео)");
            } catch (Exception e2) {
                Log.e(TAG, "bind analysis+photo failed, fallback to analysis only", e2);
                imageCapture = null;
                try {
                    camera = cameraProvider.bindToLifecycle(this, sel, analysis);
                    Log.i(TAG, "Camera bound: analysis only");
                    updateNotif("Детекция активна ✓ (только детекция)");
                } catch (Exception e3) {
                    Log.e(TAG, "bind failed completely", e3);
                    updateNotif("❌ Не удалось запустить камеру");
                }
            }
        }
    }

    /* ====== MOTION HANDLER ====== */

    private void onMotion(float score, float frac) {
        if (!running) return;
        long now = System.currentTimeMillis();
        if (now < cooldownUntil) return;
        cooldownUntil = now + cooldownSecs * 1000L;

        Log.i(TAG, "MOTION score=" + score + " frac=" + frac);

        if (recordVideo && videoCapture != null) startVideoRecording();
        if (recordPhoto && imageCapture != null) takePhotos();

        int percent = Math.max(1, Math.round(frac * 100));
        String time = nowTime();

        addEventToPrefs(time, percent, null);
        if (enableAlerts) sendMotionAlert(percent);

        // Telegram: уведомление о движении
        if (telegramEnabled && telegramToken != null && telegramToken.length() > 10) {
            sendTelegram("🎯 Движение обнаружено!\nИнтенсивность: " + percent + "%\nВремя: " + time);
        }

        if (MotionDetectorPlugin.hasListenersSafe("motionEvent")) {
            try {
                JSONObject ev = new JSONObject();
                ev.put("time", time);
                ev.put("intensity", percent);
                MotionDetectorPlugin.emitEvent("motionEvent", ev.toString());
            } catch (Exception ignored) {}
        }
    }

    /* ====== TELEGRAM ====== */

    /** Отправить текстовое сообщение в Telegram бота (в фоне) */
    private void sendTelegram(String text) {
        final String token = telegramToken;
        final String chatId = telegramChatId;
        if (token == null || chatId == null || token.isEmpty() || chatId.isEmpty()) return;
        final String fullText = text;
        new Thread(() -> {
            try {
                java.net.URL url = new java.net.URL("https://api.telegram.org/bot" + token + "/sendMessage");
                java.net.HttpURLConnection con = (java.net.HttpURLConnection) url.openConnection();
                con.setRequestMethod("POST");
                con.setDoOutput(true);
                con.setConnectTimeout(10000);
                con.setReadTimeout(10000);
                // Charset header: Telegram может трактовать тело как Latin-1 без него
                con.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8");
                String body = "chat_id=" + java.net.URLEncoder.encode(chatId, "UTF-8")
                        + "&text=" + java.net.URLEncoder.encode(fullText, "UTF-8");
                con.getOutputStream().write(body.getBytes("UTF-8"));
                int code = con.getResponseCode();
                Log.i(TAG, "Telegram sendMessage: " + code);
                con.disconnect();
            } catch (Exception e) {
                Log.e(TAG, "Telegram send failed", e);
            }
        }, "tg-send").start();
    }

    /** Отправить фото (Uri из MediaStore) в Telegram */
    private void sendTelegramPhoto(Uri uri, String caption) {
        final String token = telegramToken;
        final String chatId = telegramChatId;
        if (token == null || chatId == null || token.isEmpty() || chatId.isEmpty() || uri == null) return;
        new Thread(() -> {
            try {
                String boundary = "----KAS" + System.currentTimeMillis();
                java.net.URL url = new java.net.URL("https://api.telegram.org/bot" + token + "/sendPhoto");
                java.net.HttpURLConnection con = (java.net.HttpURLConnection) url.openConnection();
                con.setRequestMethod("POST");
                con.setDoOutput(true);
                con.setConnectTimeout(15000);
                con.setReadTimeout(30000);
                con.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);

                java.io.DataOutputStream out = new java.io.DataOutputStream(con.getOutputStream());
                // chat_id
                out.writeBytes("--" + boundary + "\r\n");
                out.writeBytes("Content-Disposition: form-data; name=\"chat_id\"\r\n\r\n");
                out.writeBytes(chatId + "\r\n");
                // caption
                out.writeBytes("--" + boundary + "\r\n");
                out.writeBytes("Content-Disposition: form-data; name=\"caption\"\r\n\r\n");
                out.writeBytes(java.net.URLEncoder.encode(caption, "UTF-8") + "\r\n");
                // photo
                out.writeBytes("--" + boundary + "\r\n");
                out.writeBytes("Content-Disposition: form-data; name=\"photo\"; filename=\"motion.jpg\"\r\n");
                out.writeBytes("Content-Type: image/jpeg\r\n\r\n");
                java.io.InputStream in = getContentResolver().openInputStream(uri);
                if (in == null) { out.close(); con.disconnect(); return; }
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                in.close();
                out.writeBytes("\r\n--" + boundary + "--\r\n");
                out.flush();
                out.close();
                int code = con.getResponseCode();
                Log.i(TAG, "Telegram sendPhoto: " + code);
                con.disconnect();
            } catch (Exception e) {
                Log.e(TAG, "Telegram photo failed", e);
            }
        }, "tg-photo").start();
    }

    private String nowTime() {
        return new SimpleDateFormat("dd.MM HH:mm:ss", Locale.US).format(new Date());
    }

    private void addEventToPrefs(String time, int intensity, String file) {
        try {
            JSONArray arr = readEventsStatic(this);
            JSONObject ev = new JSONObject();
            ev.put("id", EVENT_SEQ.incrementAndGet());
            ev.put("type", "event");
            ev.put("time", time);
            ev.put("intensity", intensity);
            if (file != null) ev.put("file", file);
            arr.put(ev);
            while (arr.length() > 200) arr.remove(0);
            getSharedPreferences(EVENTS_PREFS, MODE_PRIVATE).edit().putString("events", arr.toString()).apply();
        } catch (Exception e) {
            Log.e(TAG, "addEvent failed", e);
        }
    }

    /** Журнал: из статики (вызывает плагин, даже когда сервис уже создан/жив) */
    public static JSONArray readEventsStatic(Context ctx) {
        try {
            String raw = ctx.getSharedPreferences(EVENTS_PREFS, MODE_PRIVATE).getString("events", "[]");
            return new JSONArray(raw);
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    public static void clearEventsStatic(Context ctx) {
        ctx.getSharedPreferences(EVENTS_PREFS, MODE_PRIVATE).edit().putString("events", "[]").apply();
    }

    /* ====== VIDEO ====== */

    private void startVideoRecording() {
        stopVideoRecording();
        if (videoCapture == null || recorder == null) return;

        try {
            final String pendingName = "motion_" + ts();
            androidx.camera.video.PendingRecording pending;

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStoreOutputOptions mso =
                    new MediaStoreOutputOptions.Builder(getContentResolver(),
                        android.provider.MediaStore.Video.Media.getContentUri(android.provider.MediaStore.VOLUME_EXTERNAL_PRIMARY))
                        .setContentValues(videoContentValues(pendingName))
                        .build();
                pending = recorder.prepareRecording(this, mso);
            } else {
                File f = MediaSaver.legacyVideoFile();
                pending = recorder.prepareRecording(this, new FileOutputOptions.Builder(f).build());
            }

            activeRecording = pending
                .start(ContextCompat.getMainExecutor(this),
                    event -> {
                        if (event instanceof VideoRecordEvent.Start) {
                            Log.i(TAG, "Video started: " + pendingName);
                        } else if (event instanceof VideoRecordEvent.Finalize) {
                            VideoRecordEvent.Finalize fin = (VideoRecordEvent.Finalize) event;
                            if (!fin.hasError()) {
                                Log.i(TAG, "Video saved: " + pendingName);
                                addEventToPrefs(nowTime(), 0, pendingName + ".mp4");
                                notifySavedFile("🎥 Видео сохранено", pendingName, null, "video/mp4");
                            } else {
                                Log.e(TAG, "Video error: " + fin.getError());
                            }
                            activeRecording = null;
                        }
                    });

            final Recording rec = activeRecording;
            cameraExec.execute(() -> {
                try { Thread.sleep(videoDurSec * 1000L); } catch (InterruptedException ignored) {}
                try {
                    if (rec != null && rec == activeRecording) {
                        rec.stop();
                        activeRecording = null;
                        // применяем отложенный поворот после окончания тревоги
                        Integer pend = pendingRotation;
                        if (pend != null && running) {
                            pendingRotation = null;
                            android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
                            h.post(() -> applyRotationNow(pend));
                        }
                    }
                } catch (Exception ignored) {}
            });

        } catch (Exception e) {
            Log.e(TAG, "startVideoRecording failed", e);
        }
    }

    private void stopVideoRecording() {
        try {
            if (activeRecording != null) { activeRecording.stop(); activeRecording = null; }
        } catch (Exception ignored) {}
        // Запись завершилась — применяем отложенный поворот кадра (если телефон перевернули во время тревоги)
        Integer pending = pendingRotation;
        if (pending != null && running) {
            pendingRotation = null;
            applyRotationNow(pending);
        }
    }

    private String ts() {
        return new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
    }

    private android.content.ContentValues videoContentValues(String name) {
        android.content.ContentValues cv = new android.content.ContentValues();
        cv.put(android.provider.MediaStore.Video.Media.DISPLAY_NAME, name + ".mp4");
        cv.put(android.provider.MediaStore.Video.Media.MIME_TYPE, "video/mp4");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            cv.put(android.provider.MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/KAS-detector");
        }
        return cv;
    }

    /* ====== PHOTOS ====== */

    private void takePhotos() {
        final int count = maxPhotos;
        if (photoExec == null || photoExec.isShutdown()) return;
        try {
            photoExec.execute(() -> {
                for (int i = 0; i < count && running; i++) {
                    try {
                        new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> takeSinglePhoto());
                        Thread.sleep(photoInterval * 1000L);
                    } catch (InterruptedException e) { break; }
                }
            });
        } catch (Exception ignored) {}
    }

    private void takeSinglePhoto() {
        if (imageCapture == null || !running) return;

        try {
            ImageCapture.OutputFileOptions opts;
            final String name = "motion_" + MediaSaver.timestamp() + ".jpg";
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                android.content.ContentValues cv = new android.content.ContentValues();
                cv.put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, name);
                cv.put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
                cv.put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/KAS-detector");
                Uri photoUri = android.provider.MediaStore.Images.Media.getContentUri(android.provider.MediaStore.VOLUME_EXTERNAL_PRIMARY);
                opts = new ImageCapture.OutputFileOptions.Builder(getContentResolver(), photoUri, cv).build();
            } else {
                File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "KAS-detector");
                if (!dir.exists()) dir.mkdirs();
                opts = new ImageCapture.OutputFileOptions.Builder(new File(dir, name)).build();
            }
            imageCapture.takePicture(opts, ContextCompat.getMainExecutor(this),
                new ImageCapture.OnImageSavedCallback() {
                    @Override public void onImageSaved(ImageCapture.OutputFileResults results) {
                        Log.i(TAG, "Photo saved: " + name);
                        addEventToPrefs(nowTime(), 0, name);
                        notifySavedFile("📷 Фото сохранено", name, results.getSavedUri(), "image/jpeg");
                        // Telegram: отправляем первое фото события
                        if (telegramEnabled && results.getSavedUri() != null) {
                            sendTelegramPhoto(results.getSavedUri(), "📷 KAS-detector: движение " + nowTime());
                        }
                    }
                    @Override public void onError(ImageCaptureException exc) {
                        Log.e(TAG, "Photo failed: " + exc.getMessage());
                    }
                });
        } catch (Exception e) {
            Log.e(TAG, "takeSinglePhoto failed", e);
        }
    }

    /* ====== NOTIFICATIONS ====== */

    private void notifySavedFile(String title, String name, Uri uri, String mime) {
        if (!enableSaveNotifs) return;
        try {
            NotificationCompat.Builder b = new NotificationCompat.Builder(this, ALERT_CHANNEL_ID)
                    .setSmallIcon(android.R.drawable.ic_menu_save)
                    .setContentTitle(title)
                    .setContentText(name)
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                    .setAutoCancel(true);
            if (uri != null) {
                Intent view = new Intent(Intent.ACTION_VIEW);
                view.setDataAndType(uri, mime != null ? mime : "video/mp4");
                view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                PendingIntent pi = PendingIntent.getActivity(this, name.hashCode(), view,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                b.setContentIntent(pi);
            }
            getSystemService(NotificationManager.class).notify(NOTIF_ID + 2 + (Math.abs(name.hashCode()) % 1000), b.build());
        } catch (Exception ignored) {}
    }

    private void sendMotionAlert(int percent) {
        try {
            Notification n = new NotificationCompat.Builder(this, ALERT_CHANNEL_ID)
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentTitle("🎯 Движение обнаружено!")
                    .setContentText("Интенсивность: " + percent + "%")
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setCategory(NotificationCompat.CATEGORY_ALARM)
                    .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                    .setAutoCancel(true)
                    .build();
            getSystemService(NotificationManager.class).notify(NOTIF_ID + 1, n);
        } catch (Exception ignored) {}
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = getSystemService(NotificationManager.class);
            NotificationChannel fg = new NotificationChannel(CHANNEL_ID, "Фоновая детекция", NotificationManager.IMPORTANCE_LOW);
            fg.setDescription("Постоянное уведомление сервиса детекции");
            fg.setShowBadge(false);
            nm.createNotificationChannel(fg);
            NotificationChannel alert = new NotificationChannel(ALERT_CHANNEL_ID, "Обнаружение движения", NotificationManager.IMPORTANCE_HIGH);
            alert.setDescription("Уведомления о движении и сохранённых записях");
            alert.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            nm.createNotificationChannel(alert);
        }
    }

    private Notification buildNotif(String text) {
        PendingIntent pi = PendingIntent.getActivity(
                this, 0, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        // Кнопка "Стоп" прямо в уведомлении — выключает детекцию без открытия приложения
        Intent stop = new Intent(this, MotionDetectionService.class);
        stop.setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(
                this, 2, stop,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_CANCEL_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("KAS-detector Pro")
                .setContentText(text)
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setContentIntent(pi)
                .setOngoing(true)
                .setWhen(System.currentTimeMillis())
                .addAction(0, "⏹ Стоп", stopPi)
                .build();
    }

    private void updateNotif(String text) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) nm.notify(NOTIF_ID, buildNotif(text));
    }

    @Override public void onDestroy() {
        super.onDestroy();
        runStop();
        if (cameraExec != null) cameraExec.shutdownNow();
        if (photoExec != null) photoExec.shutdownNow();
        releaseWakeLock();
        if (current == this) current = null;
    }

    @Override public Lifecycle getLifecycle() { return lifecycle; }

    /** Пользователь смахнул приложение из недавних — детекция продолжается, это фича.
     *  Перезапускаем сервис, чтобы система его не прибила вместе с процессом. */
    @Override public void onTaskRemoved(Intent rootIntent) {
        super.onTaskRemoved(rootIntent);
        if (running && settings().getBoolean("autoRestart", false)) {
            Log.i(TAG, "Task removed — scheduling service restart");
            try {
                android.app.AlarmManager am = (android.app.AlarmManager) getSystemService(Context.ALARM_SERVICE);
                Intent i = new Intent(this, MotionDetectionService.class);
                i.setAction(ACTION_START);
                android.app.PendingIntent pi = android.app.PendingIntent.getForegroundService(
                        this, 1, i, android.app.PendingIntent.FLAG_UPDATE_CURRENT | android.app.PendingIntent.FLAG_IMMUTABLE);
                am.setExactAndAllowWhileIdle(android.app.AlarmManager.ELAPSED_REALTIME_WAKEUP,
                        android.os.SystemClock.elapsedRealtime() + 2000, pi);
            } catch (Exception e) {
                Log.w(TAG, "taskRemoved restart failed: " + e.getMessage());
            }
        }
    }

    public static boolean isRunning() { return current != null && current.running; }
}
