package com.kas.motiondetector;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.util.Log;
import android.widget.Toast;

import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {

    private static final String TAG = "KAS-MainActivity";
    private static final int REQ_PERMS = 9001;
    private static final int REQ_BATTERY = 9002;
    private static boolean permsRequested = false;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        // Плагин должен быть зарегистрирован ДО загрузки Bridge —
        // Capacitor регистрирует плагины, когда Bridge создаётся в onCreate.
        registerPlugin(MotionDetectorPlugin.class);
        Log.i(TAG, "MotionDetectorPlugin registered");

        super.onCreate(savedInstanceState);

        // Разрешения и батарею запрашиваем ПОСЛЕ super.onCreate (после создания Bridge),
        // и только один раз — иначе onResume → recreate() → повторный запрос.
        if (!permsRequested) {
            permsRequested = true;
            requestNeededPermissions();
            // Батарею откладываем, чтобы диалог не конфликтовал с диалогом разрешений
            getWindow().getDecorView().postDelayed(this::requestIgnoreBatteryOptimizations, 800);
        }
    }

    private void requestNeededPermissions() {
        try {
            java.util.List<String> need = new java.util.ArrayList<>();
            if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                need.add(Manifest.permission.CAMERA);
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                    && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                need.add(Manifest.permission.POST_NOTIFICATIONS);
            }
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                need.add(Manifest.permission.RECORD_AUDIO);
            }
            // Чтение галереи (Android 13+) — без этого MediaStore возвращает пустые списки
            if (Build.VERSION.SDK_INT >= 33) {
                if (checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES) != PackageManager.PERMISSION_GRANTED) {
                    need.add(Manifest.permission.READ_MEDIA_IMAGES);
                }
                if (checkSelfPermission(Manifest.permission.READ_MEDIA_VIDEO) != PackageManager.PERMISSION_GRANTED) {
                    need.add(Manifest.permission.READ_MEDIA_VIDEO);
                }
            } else if (Build.VERSION.SDK_INT < 33 && Build.VERSION.SDK_INT >= 29) {
                // Android 10-12 — legacy-хранилище не требует, MediaStore доступен
            }
            if (!need.isEmpty()) {
                requestPermissions(need.toArray(new String[0]), REQ_PERMS);
            }
        } catch (Exception e) {
            Log.e(TAG, "requestPermissions failed", e);
        }
    }

    /** Системный диалог "Отключить оптимизацию батареи для приложения" */
    private void requestIgnoreBatteryOptimizations() {
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm == null) return;
            if (pm.isIgnoringBatteryOptimizations(getPackageName())) return;

            Intent intent = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            intent.setData(Uri.parse("package:" + getPackageName()));
            startActivityForResult(intent, REQ_BATTERY);
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
                Toast.makeText(this, "Найдите KAS-detector Pro и отключите оптимизацию батареи", Toast.LENGTH_LONG).show();
            } catch (Exception ignored) {}
        }
    }
}
