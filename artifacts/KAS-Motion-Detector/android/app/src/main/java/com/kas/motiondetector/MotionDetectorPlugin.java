package com.kas.motiondetector;

import android.content.Context;

import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

import org.json.JSONArray;

/**
 * Capacitor-РїР»Р°РіРёРЅ: РјРѕСЃС‚ JS в†” MotionDetectionService.
 * Р—Р°РїСѓСЃРєР°РµС‚ foreground-СЃРµСЂРІРёСЃ СЃ РєР°РјРµСЂРѕР№ (РµРґРёРЅСЃС‚РІРµРЅРЅС‹Р№ РІР»Р°РґРµР»РµС† РєР°РјРµСЂС‹).
 * РЎРѕР±С‹С‚РёСЏ СЃРµСЂРІРёСЃСѓ РїРµСЂРµРґР°СЋС‚СЃСЏ С‡РµСЂРµР· notifyListeners: previewFrame, motionEvent, stateEvent.
 */
@CapacitorPlugin(name = "MotionDetector")
public class MotionDetectorPlugin extends Plugin {

    private static final String TAG = "MotionDetectorPlugin";

    /** Р“Р»РѕР±Р°Р»СЊРЅС‹Р№ РјРѕСЃС‚ РґР»СЏ СЃРѕР±С‹С‚РёР№ РёР· СЃРµСЂРІРёСЃР° (СЃРµСЂРІРёСЃ РЅРµ РёРјРµРµС‚ СЃСЃС‹Р»РєРё РЅР° РёРЅСЃС‚Р°РЅСЃ РїР»Р°РіРёРЅР°) */
    private static volatile MotionDetectorPlugin instance = null;

    @Override
    public void load() {
        super.load();
        instance = this;
        // РЎРµСЂРІРёСЃ РјРѕРі Р±С‹С‚СЊ СѓР¶Рµ Р·Р°РїСѓС‰РµРЅ (СЂРµСЃС‚Р°СЂС‚ WebView) вЂ” СЃРѕРѕР±С‰Р°РµРј СЃРѕСЃС‚РѕСЏРЅРёРµ
        try {
            JSObject st = new JSObject();
            st.put("running", MotionDetectionService.isRunning());
            notifyListeners("stateEvent", st);
        } catch (Exception ignored) {}
    }

    @Override
    protected void handleOnDestroy() {
        if (instance == this) instance = null;
        super.handleOnDestroy();
    }

    public static boolean hasListenersSafe(String event) {
        MotionDetectorPlugin p = instance;
        if (p == null || p.getBridge() == null) return false;
        try {
            return p.getBridge().getWebView() != null;
        } catch (Exception e) {
            return false;
        }
    }

    public static void emitEvent(String event, Object data) {
        MotionDetectorPlugin p = instance;
        if (p == null || p.getBridge() == null) return;
        try {
            JSObject obj = new JSObject();
            if (data instanceof JSObject) {
                JSObject src = (JSObject) data;
                for (java.util.Iterator<String> it = src.keys(); it.hasNext(); ) {
                    String k = it.next();
                    obj.put(k, src.opt(k));
                }
            } else if (data != null) {
                obj.put("data", data);
            }
            p.notifyListeners(event, obj);
        } catch (Exception e) {
            android.util.Log.w(TAG, "emitEvent failed: " + e.getMessage());
        }
    }

    @PluginMethod
    public void startDetection(PluginCall call) {
        Context ctx = getContext();

        // РџСЂРѕРІРµСЂСЏРµРј СЂР°Р·СЂРµС€РµРЅРёСЏ Р”Рћ СЃС‚Р°СЂС‚Р° вЂ” РёРЅР°С‡Рµ startForeground(camera) РєСЂР°С€РёС‚СЃСЏ РЅР° Android 14+
        if (ctx.checkSelfPermission(android.Manifest.permission.CAMERA)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            call.reject("NO_CAMERA_PERMISSION: СЂР°Р·СЂРµС€РёС‚Рµ РґРѕСЃС‚СѓРї Рє РєР°РјРµСЂРµ");
            return;
        }
        if (android.os.Build.VERSION.SDK_INT >= 33
                && ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            // РЈРІРµРґРѕРјР»РµРЅРёСЏ РЅРµ РєСЂРёС‚РёС‡РЅС‹ вЂ” РїСЂРѕРґРѕР»Р¶Р°РµРј, РЅРѕ РїСЂРµРґСѓРїСЂРµРґРёРј
            android.util.Log.w(TAG, "POST_NOTIFICATIONS not granted вЂ” alerts will be silent");
        }

        android.content.Intent i = new android.content.Intent(ctx, MotionDetectionService.class);
        i.setAction(MotionDetectionService.ACTION_START);

        i.putExtra("cameraSource",          call.getString("cameraSource", "back"));
        i.putExtra("sensitivity",           call.getInt("sensitivity", 50));
        i.putExtra("cooldownSeconds",       call.getInt("cooldownSeconds", 5));
        i.putExtra("videoDurationSeconds",  call.getInt("videoDurationSeconds", 10));
        i.putExtra("photoIntervalSeconds",  call.getInt("photoIntervalSeconds", 2));
        i.putExtra("maxPhotosPerEvent",     call.getInt("maxPhotosPerEvent", 10));
        i.putExtra("recordVideo",           call.getBoolean("recordVideo", true));
        i.putExtra("recordPhoto",           call.getBoolean("recordPhoto", false));
        i.putExtra("enableAlerts",          call.getBoolean("enableAlerts", true));
        i.putExtra("enableSaveNotifs",      call.getBoolean("enableSaveNotifs", true));
        i.putExtra("telegramToken",         call.getString("telegramToken", ""));
        i.putExtra("telegramChatId",        call.getString("telegramChatId", ""));
        i.putExtra("telegramEnabled",       call.getBoolean("telegramEnabled", false));
        i.putExtra("startDelaySeconds",     call.getInt("startDelaySeconds", 0));

        try {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                ctx.startForegroundService(i);
            } else {
                ctx.startService(i);
            }
            JSObject ret = new JSObject();
            ret.put("success", true);
            call.resolve(ret);
        } catch (Exception e) {
            android.util.Log.e(TAG, "Failed to start service: " + e.getMessage());
            // Android 12+: FGS РЅРµР»СЊР·СЏ СЃС‚Р°СЂС‚РѕРІР°С‚СЊ РёР· background вЂ” РїСЂРѕР±СѓРµРј РёР· Р°РєС‚РёРІРёС‚Рё
            try {
                android.app.Activity act = getBridge() != null ? getBridge().getActivity() : null;
                if (act != null) {
                    final android.content.Intent fi = i;
                    act.runOnUiThread(() -> {
                        try {
                            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                                act.startForegroundService(fi);
                            } else {
                                act.startService(fi);
                            }
                        } catch (Exception e2) {
                            android.util.Log.e(TAG, "retry start failed: " + e2.getMessage());
                        }
                    });
                    JSObject ret = new JSObject();
                    ret.put("success", true);
                    call.resolve(ret);
                    return;
                }
            } catch (Exception ignored) {}
            call.reject("Start failed: " + e.getMessage());
        }
    }

    @PluginMethod
    public void stopDetection(PluginCall call) {
        Context ctx = getContext();
        android.content.Intent i = new android.content.Intent(ctx, MotionDetectionService.class);
        i.setAction(MotionDetectionService.ACTION_STOP);
        try {
            // Р’РђР–РќРћ: РѕР±С‹С‡РЅС‹Р№ startService, РќР• startForegroundService вЂ” РёРЅР°С‡Рµ Android 12+
            // С‚СЂРµР±СѓРµС‚ startForeground() РІ С‚РµС‡РµРЅРёРµ 5 СЃРµРє Рё РєСЂР°С€РёС‚ СЃРµСЂРІРёСЃ, РєРѕС‚РѕСЂС‹Р№ СЃСЂР°Р·Сѓ РѕСЃС‚Р°РЅР°РІР»РёРІР°РµС‚СЃСЏ
            ctx.startService(i);
        } catch (Exception e) {
            android.util.Log.e(TAG, "Failed to stop service", e);
            try {
                // РЎРµСЂРІРёСЃ РјРѕРі Р±С‹С‚СЊ СѓР±РёС‚ вЂ” С€Р»С‘Рј STOP С‡РµСЂРµР· foreground-СЃС‚Р°СЂС‚ С‚РѕР»СЊРєРѕ РІ РєСЂР°Р№РЅРµРј СЃР»СѓС‡Р°Рµ
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    ctx.startForegroundService(i);
                }
            } catch (Exception ignored) {}
        }
        JSObject ret = new JSObject();
        ret.put("success", true);
        // Р¤Р»Р°Рі Р°РІС‚Рѕ-СЂРµСЃС‚Р°СЂС‚Р° РіР°СЃРёРј СЃСЂР°Р·Сѓ вЂ” РґР°Р¶Рµ РµСЃР»Рё СЃРµСЂРІРёСЃ РµС‰С‘ РѕСЃС‚Р°РЅР°РІР»РёРІР°РµС‚СЃСЏ,
        // СЃРёСЃС‚РµРјР° РµРіРѕ РЅРµ resurrect
        ret.put("running", false);
        call.resolve(ret);
    }

    @PluginMethod
    public void isRunning(PluginCall call) {
        JSObject ret = new JSObject();
        ret.put("running", MotionDetectionService.isRunning());
        call.resolve(ret);
    }

    /** Р–СѓСЂРЅР°Р» СЃРѕР±С‹С‚РёР№: С‡РёС‚Р°РµС‚СЃСЏ РёР· SharedPreferences (СЂР°Р±РѕС‚Р°РµС‚ РґР°Р¶Рµ РµСЃР»Рё СЃРµСЂРІРёСЃ СѓР¶Рµ РѕСЃС‚Р°РЅРѕРІР»РµРЅ) */
    @PluginMethod
    public void getEvents(PluginCall call) {
        try {
            org.json.JSONArray arr = MotionDetectionService.readEventsStatic(getContext());
            JSArray js = new JSArray();
            for (int i = 0; i < arr.length(); i++) {
                js.put(arr.getJSONObject(i));
            }
            JSObject ret = new JSObject();
            ret.put("events", js);
            call.resolve(ret);
        } catch (Exception e) {
            JSObject ret = new JSObject();
            ret.put("events", new JSArray());
            call.resolve(ret);
        }
    }

    /** РћС‡РёСЃС‚РєР° Р¶СѓСЂРЅР°Р»Р° */
    @PluginMethod
    public void clearEvents(PluginCall call) {
        MotionDetectionService.clearEventsStatic(getContext());
        JSObject ret = new JSObject();
        ret.put("success", true);
        call.resolve(ret);
    }

    /** РќР°РґС‘Р¶РЅРѕРµ С‡С‚РµРЅРёРµ MediaStore id РёР· JS: С‡РёСЃР»Р° РїСЂРёС…РѕРґСЏС‚ РєР°Рє Integer/Double (JS long С‚РµСЂСЏРµС‚СЃСЏ),
     *  РїРѕСЌС‚РѕРјСѓ РїР°СЂСЃРёРј СЃР°РјРё вЂ” Number, Integer, Long, Double, String. */
    private static Long mediaId(PluginCall call) {
        Object v = call.getData().opt("id");
        if (v == null) return null;
        if (v instanceof Number) return ((Number) v).longValue();
        try {
            String s = v.toString().trim();
            if (s.endsWith(".0")) s = s.substring(0, s.length() - 2);
            return Long.parseLong(s);
        } catch (Exception e) {
            return null;
        }
    }

    /** Р—Р°РїСЂРѕСЃРёС‚СЊ СЂР°Р·СЂРµС€РµРЅРёСЏ РЅР° С‡С‚РµРЅРёРµ РјРµРґРёР° (READ_MEDIA_IMAGES/VIDEO, Android 13+) */
    @PluginMethod
    public void requestMediaPermission(PluginCall call) {
        JSObject ret = new JSObject();
        if (android.os.Build.VERSION.SDK_INT < 33) {
            ret.put("granted", true);
            call.resolve(ret);
            return;
        }
        java.util.List<String> need = new java.util.ArrayList<>();
        Context ctx = getContext();
        if (ctx.checkSelfPermission(android.Manifest.permission.READ_MEDIA_IMAGES)
                != android.content.pm.PackageManager.PERMISSION_GRANTED)
            need.add(android.Manifest.permission.READ_MEDIA_IMAGES);
        if (ctx.checkSelfPermission(android.Manifest.permission.READ_MEDIA_VIDEO)
                != android.content.pm.PackageManager.PERMISSION_GRANTED)
            need.add(android.Manifest.permission.READ_MEDIA_VIDEO);
        if (need.isEmpty()) {
            ret.put("granted", true);
            call.resolve(ret);
            return;
        }
        try {
            // Р”РёР°Р»РѕРі СЂР°Р·СЂРµС€РµРЅРёР№; СЂРµР·СѓР»СЊС‚Р°С‚ РїСЂРёРґС‘С‚ РїСЂРё РІРѕР·РІСЂР°С‚Рµ С„РѕРєСѓСЃР° вЂ”
            // JS РїРµСЂРµР·Р°РіСЂСѓР·РёС‚ СЃРїРёСЃРѕРє РїРѕ visibilitychange
            pluginRequestPermissions(need.toArray(new String[0]), 9003);
            ret.put("granted", false);
            ret.put("requested", true);
        } catch (Exception e) {
            android.util.Log.w(TAG, "requestMediaPermission: " + e.getMessage());
            ret.put("granted", false);
        }
        call.resolve(ret);
    }

    /** Р“Р°Р»РµСЂРµСЏ: СЃРїРёСЃРѕРє РјРµРґРёР° РёР· MediaStore (Movies/KAS-detector + Pictures/KAS-detector) */
    @PluginMethod
    public void listMedia(PluginCall call) {
        JSObject ret = new JSObject();
        JSArray out = new JSArray();
        Context ctx = getContext();
        try {
            // Р”РёР°РіРЅРѕСЃС‚РёРєР° СЂР°Р·СЂРµС€РµРЅРёР№: Р±РµР· READ_MEDIA_* РЅР° Android 13+ MediaStore РїСѓСЃС‚
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                boolean img = ctx.checkSelfPermission(android.Manifest.permission.READ_MEDIA_IMAGES)
                        == android.content.pm.PackageManager.PERMISSION_GRANTED;
                boolean vid = ctx.checkSelfPermission(android.Manifest.permission.READ_MEDIA_VIDEO)
                        == android.content.pm.PackageManager.PERMISSION_GRANTED;
                if (!img && !vid) {
                    ret.put("items", out);
                    ret.put("error", "no_permission");
                    call.resolve(ret);
                    return;
                }
            }
            android.content.ContentResolver cr = ctx.getContentResolver();
            String[] projection = new String[] {
                    android.provider.MediaStore.MediaColumns._ID,
                    android.provider.MediaStore.MediaColumns.DISPLAY_NAME,
                    android.provider.MediaStore.MediaColumns.MIME_TYPE,
                    android.provider.MediaStore.MediaColumns.SIZE,
                    android.provider.MediaStore.MediaColumns.DATE_ADDED,
                    android.provider.MediaStore.MediaColumns.DURATION,
                    android.provider.MediaStore.MediaColumns.WIDTH,
                    android.provider.MediaStore.MediaColumns.HEIGHT
            };
            String selection = "(" + android.provider.MediaStore.MediaColumns.MIME_TYPE + " LIKE 'image/%' OR "
                    + android.provider.MediaStore.MediaColumns.MIME_TYPE + " LIKE 'video/%') AND "
                    + "(" + android.provider.MediaStore.MediaColumns.RELATIVE_PATH + " LIKE '%KAS-detector%')";
            String sortOrder = android.provider.MediaStore.MediaColumns.DATE_ADDED + " DESC";

            android.net.Uri uri = android.provider.MediaStore.Files.getContentUri(
                    android.os.Build.VERSION.SDK_INT >= 29
                            ? android.provider.MediaStore.VOLUME_EXTERNAL_PRIMARY
                            : "external");
            android.database.Cursor c = cr.query(uri, projection, selection, null, null);
            if (c != null) {
                int idxId = c.getColumnIndexOrThrow(android.provider.MediaStore.MediaColumns._ID);
                int idxName = c.getColumnIndexOrThrow(android.provider.MediaStore.MediaColumns.DISPLAY_NAME);
                int idxMime = c.getColumnIndexOrThrow(android.provider.MediaStore.MediaColumns.MIME_TYPE);
                int idxSize = c.getColumnIndexOrThrow(android.provider.MediaStore.MediaColumns.SIZE);
                int idxDate = c.getColumnIndexOrThrow(android.provider.MediaStore.MediaColumns.DATE_ADDED);
                int idxDur = c.getColumnIndexOrThrow(android.provider.MediaStore.MediaColumns.DURATION);
                int idxW = c.getColumnIndexOrThrow(android.provider.MediaStore.MediaColumns.WIDTH);
                int idxH = c.getColumnIndexOrThrow(android.provider.MediaStore.MediaColumns.HEIGHT);

                while (c.moveToNext() && out.length() < 500) {
                    String mime = c.getString(idxMime);
                    JSObject it = new JSObject();
                    it.put("id", c.getLong(idxId));
                    it.put("name", c.getString(idxName));
                    it.put("mime", mime);
                    it.put("size", c.getLong(idxSize));
                    it.put("date", c.getLong(idxDate));
                    it.put("duration", c.getLong(idxDur));
                    it.put("width", c.getInt(idxW));
                    it.put("height", c.getInt(idxH));
                    it.put("type", mime != null && mime.startsWith("video") ? "video" : "photo");
                    out.put(it);
                }
                c.close();
            }
        } catch (Exception e) {
            android.util.Log.e(TAG, "listMedia failed", e);
        }
        ret.put("items", out);
        call.resolve(ret);
    }

    private static int idxMimeOr(int v, int d) { return v; } // Р·Р°РіР»СѓС€РєР° (РЅРµ РёСЃРїРѕР»СЊР·СѓРµС‚СЃСЏ)

    /** РўРµСЃС‚ РѕС‚РїСЂР°РІРєРё РІ Telegram: РІРѕР·РІСЂР°С‰Р°РµС‚ РєРѕРґ РѕС‚РІРµС‚Р° Рё С‚РµРєСЃС‚ РѕС€РёР±РєРё API */
    @PluginMethod
    public void testTelegram(PluginCall call) {
        final String token = call.getString("token", "");
        final String chatId = call.getString("chatId", "");
        final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
        if (token.isEmpty() || chatId.isEmpty()) {
            JSObject r = new JSObject();
            r.put("ok", false);
            r.put("code", 0);
            r.put("description", "Р—Р°РїРѕР»РЅРёС‚Рµ С‚РѕРєРµРЅ Рё chat id");
            call.resolve(r);
            return;
        }
        new Thread(() -> {
            JSObject r = new JSObject();
            try {
                java.net.URL url = new java.net.URL("https://api.telegram.org/bot" + token + "/sendMessage");
                java.net.HttpURLConnection con = (java.net.HttpURLConnection) url.openConnection();
                con.setRequestMethod("POST");
                con.setDoOutput(true);
                con.setConnectTimeout(10000);
                con.setReadTimeout(10000);
                // Charset headers: otherwise Telegram may treat body as Latin-1 -> mojibake in Cyrillic
                con.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8");
                con.setRequestProperty("Accept-Charset", "UTF-8");
                String body = "chat_id=" + java.net.URLEncoder.encode(chatId, "UTF-8")
                        + "&text=" + java.net.URLEncoder.encode("KAS-detector: test OK", "UTF-8");
                con.getOutputStream().write(body.getBytes("UTF-8"));
                int code = con.getResponseCode();
                String resp = "";
                try {
                    java.io.InputStream is = code >= 400 ? con.getErrorStream() : con.getInputStream();
                    if (is != null) {
                        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                        byte[] buf = new byte[2048];
                        int n;
                        while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
                        resp = new String(bos.toByteArray(), "UTF-8");
                    }
                } catch (Exception ignored) {}
                r.put("code", code);
                r.put("ok", code >= 200 && code < 300);
                // Р’С‹С‚Р°СЃРєРёРІР°РµРј description РёР· JSON-РѕС‚РІРµС‚Р°
                try {
                    org.json.JSONObject jo = new org.json.JSONObject(resp);
                    r.put("description", jo.optString("description", ""));
                } catch (Exception e) {
                    r.put("description", resp.length() > 300 ? resp.substring(0, 300) : resp);
                }
                con.disconnect();
            } catch (Exception e) {
                r.put("ok", false);
                r.put("code", -1);
                r.put("description", "РЎРµС‚СЊ РЅРµРґРѕСЃС‚СѓРїРЅР°: " + e.getMessage());
            }
            final JSObject res = r;
            main.post(() -> call.resolve(res));
        }, "tg-test").start();
    }

    /** РџРѕР»РЅРѕСЂР°Р·РјРµСЂРЅС‹Р№ РєР°РґСЂ РґР»СЏ РїСЂРѕСЃРјРѕС‚СЂР°: С„РѕС‚Рѕ вЂ” РѕСЂРёРіРёРЅР°Р» (РѕРіСЂР°РЅРёС‡РµРЅ РґРѕ ~1600px),
     *  РІРёРґРµРѕ вЂ” Р±РѕР»СЊС€РѕР№ РєР°РґСЂ РёР· СЃРµСЂРµРґРёРЅС‹ СЂРѕР»РёРєР°. */
    /** Rotate bitmap by degrees, returns source if deg==0 or bmp==null. */
    private static android.graphics.Bitmap rotateBitmap(android.graphics.Bitmap bmp, int deg) {
        if (bmp == null || deg % 360 == 0) return bmp;
        try {
            android.graphics.Matrix m = new android.graphics.Matrix();
            m.postRotate(deg);
            android.graphics.Bitmap out = android.graphics.Bitmap.createBitmap(bmp, 0, 0, bmp.getWidth(), bmp.getHeight(), m, true);
            if (out != bmp) bmp.recycle();
            return out;
        } catch (Exception e) {
            return bmp;
        }
    }

    /** EXIF orientation of a JPEG -> rotation degrees (0/90/180/270). */
    private static int exifOrientation(android.content.ContentResolver cr, android.net.Uri uri) {
        try (java.io.InputStream in = cr.openInputStream(uri)) {
            android.media.ExifInterface exif = new android.media.ExifInterface(in);
            int o = exif.getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION,
                    android.media.ExifInterface.ORIENTATION_NORMAL);
            switch (o) {
                case android.media.ExifInterface.ORIENTATION_ROTATE_90:  return 90;
                case android.media.ExifInterface.ORIENTATION_ROTATE_180: return 180;
                case android.media.ExifInterface.ORIENTATION_ROTATE_270: return 270;
                default: return 0;
            }
        } catch (Exception e) {
            return 0;
        }
    }

    @PluginMethod
    public void getFullImage(PluginCall call) {
        Long id = mediaId(call);
        String type = call.getString("type", "photo");
        JSObject ret = new JSObject();
        ret.put("b64", "");
        ret.put("error", "");
        if (id == null) { call.resolve(ret); return; }
        try {
            android.graphics.Bitmap bmp = null;
            android.content.ContentResolver cr = getContext().getContentResolver();
            android.net.Uri uri = android.content.ContentUris.withAppendedId(
                    "video".equals(type)
                            ? android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                            : android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id);

            if (cr.getType(uri) == null) {
                ret.put("error", "Р¤Р°Р№Р» РЅРµ РЅР°Р№РґРµРЅ РІ РјРµРґРёР°С‚РµРєРµ");
                call.resolve(ret);
                return;
            }

            if ("video".equals(type)) {
                android.media.MediaMetadataRetriever r = new android.media.MediaMetadataRetriever();
                try {
                    r.setDataSource(getContext(), uri);
                    bmp = r.getFrameAtTime(0);
                    // Rotate frame by video rotation metadata, otherwise it may be sideways
                    String rot = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
                    int deg = rot != null ? Integer.parseInt(rot) : 0;
                    bmp = rotateBitmap(bmp, deg);
                } finally {
                    try { r.release(); } catch (Exception ignored) {}
                }
            } else {
                // РћСЂРёРіРёРЅР°Р» СЃ РѕРіСЂР°РЅРёС‡РµРЅРёРµРј РїР°РјСЏС‚Рё: СЃРЅР°С‡Р°Р»Р° СЂР°Р·РјРµСЂС‹, РїРѕС‚РѕРј СЃР¶Р°С‚Р°СЏ РІРµСЂСЃРёСЏ
                android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                try (java.io.InputStream in = cr.openInputStream(uri)) {
                    android.graphics.BitmapFactory.decodeStream(in, null, o);
                }
                int scale = 1;
                if (o.outWidth > 0) {
                    while (o.outWidth / scale > 1600 || o.outHeight / scale > 1600) scale *= 2;
                }
                android.graphics.BitmapFactory.Options o2 = new android.graphics.BitmapFactory.Options();
                o2.inSampleSize = scale;
                try (java.io.InputStream in = cr.openInputStream(uri)) {
                    bmp = android.graphics.BitmapFactory.decodeStream(in, null, o2);
                }
                // Rotate by EXIF orientation (CameraX writes it into JPEG)
                bmp = rotateBitmap(bmp, exifOrientation(cr, uri));
            }

            if (bmp != null) {
                java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, bos);
                ret.put("b64", android.util.Base64.encodeToString(bos.toByteArray(), android.util.Base64.NO_WRAP));
                bmp.recycle();
            } else {
                ret.put("error", "Р¤Р°Р№Р» РЅРµ РґРµРєРѕРґРёСЂСѓРµС‚СЃСЏ (" + type + ")");
            }
        } catch (Exception e) {
            ret.put("error", "getFullImage: " + e.getMessage());
            android.util.Log.w(TAG, "getFullImage failed: " + e.getMessage());
        }
        call.resolve(ret);
    }

    /** РњРёРЅРёР°С‚СЋСЂР° РјРµРґРёР°С„Р°Р№Р»Р°: С„РѕС‚Рѕ вЂ” BitmapFactory РёР· РїРѕС‚РѕРєР°, РІРёРґРµРѕ вЂ” РєР°РґСЂ MediaMetadataRetriever.
     *  Р’РѕР·РІСЂР°С‰Р°РµС‚ base64 JPEG + error СЃ С‚РµРєСЃС‚РѕРј РїСЂРѕР±Р»РµРјС‹ (РґР»СЏ РґРёР°РіРЅРѕСЃС‚РёРєРё). */
    @PluginMethod
    public void getThumbnail(PluginCall call) {
        Long id = mediaId(call);
        String type = call.getString("type", "photo");
        JSObject ret = new JSObject();
        ret.put("b64", "");
        ret.put("error", "");
        if (id == null) { call.resolve(ret); return; }
        try {
            android.graphics.Bitmap bmp = null;
            android.content.ContentResolver cr = getContext().getContentResolver();
            android.net.Uri uri = android.content.ContentUris.withAppendedId(
                    "video".equals(type)
                            ? android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                            : android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id);

            if (cr.getType(uri) == null) {
                ret.put("error", "Р¤Р°Р№Р» РЅРµ РЅР°Р№РґРµРЅ РІ РјРµРґРёР°С‚РµРєРµ (uri РЅРµРґРѕСЃС‚СѓРїРµРЅ)");
                call.resolve(ret);
                return;
            }

            if ("video".equals(type)) {
                android.media.MediaMetadataRetriever r = new android.media.MediaMetadataRetriever();
                try {
                    r.setDataSource(getContext(), uri);
                    bmp = r.getFrameAtTime(0);
                    // Rotate frame by video rotation metadata, otherwise it may be sideways
                    String rot = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
                    int deg = rot != null ? Integer.parseInt(rot) : 0;
                    bmp = rotateBitmap(bmp, deg);
                } finally {
                    try { r.release(); } catch (Exception ignored) {}
                }
                if (bmp == null) ret.put("error", "РќРµ СѓРґР°Р»РѕСЃСЊ РёР·РІР»РµС‡СЊ РєР°РґСЂ РІРёРґРµРѕ");
            } else {
                // Р§РёС‚Р°РµРј РЅР°РїСЂСЏРјСѓСЋ РёР· РїРѕС‚РѕРєР° (Р±РµР· deprecated Thumbnails/Media.getBitmap)
                android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                try (java.io.InputStream in = cr.openInputStream(uri)) {
                    android.graphics.BitmapFactory.decodeStream(in, null, o);
                } catch (Exception e) {
                    ret.put("error", "РќРµС‚ РґРѕСЃС‚СѓРїР° Рє С„Р°Р№Р»Сѓ: " + e.getMessage());
                    call.resolve(ret);
                    return;
                }
                int scale = 1;
                if (o.outWidth > 0) {
                    while (o.outWidth / scale > 360 || o.outHeight / scale > 360) scale *= 2;
                }
                android.graphics.BitmapFactory.Options o2 = new android.graphics.BitmapFactory.Options();
                o2.inSampleSize = scale;
                try (java.io.InputStream in = cr.openInputStream(uri)) {
                    bmp = android.graphics.BitmapFactory.decodeStream(in, null, o2);
                }
                bmp = rotateBitmap(bmp, exifOrientation(cr, uri));
                if (bmp == null) ret.put("error", "Р¤Р°Р№Р» РЅРµ РґРµРєРѕРґРёСЂСѓРµС‚СЃСЏ (РЅРµ JPEG?)");
            }
            if (bmp != null) {
                java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 70, bos);
                ret.put("b64", android.util.Base64.encodeToString(bos.toByteArray(), android.util.Base64.NO_WRAP));
                bmp.recycle();
            }
        } catch (Exception e) {
            ret.put("error", "getThumbnail: " + e.getMessage());
        }
        call.resolve(ret);
    }

    /** РЈРґР°Р»РёС‚СЊ Р’РЎР• С„Р°Р№Р»С‹ KAS-detector РёР· РјРµРґРёР°С‚РµРєРё. Р’РѕР·РІСЂР°С‰Р°РµС‚ С‡РёСЃР»Рѕ СѓРґР°Р»С‘РЅРЅС‹С…. */
    @PluginMethod
    public void deleteAllMedia(PluginCall call) {
        JSObject ret = new JSObject();
        int deleted = 0;
        try {
            android.content.ContentResolver cr = getContext().getContentResolver();
            String selection = "(" + android.provider.MediaStore.MediaColumns.MIME_TYPE + " LIKE 'image/%' OR "
                    + android.provider.MediaStore.MediaColumns.MIME_TYPE + " LIKE 'video/%') AND "
                    + "(" + android.provider.MediaStore.MediaColumns.RELATIVE_PATH + " LIKE '%KAS-detector%')";
            android.net.Uri uri = android.provider.MediaStore.Files.getContentUri(
                    android.os.Build.VERSION.SDK_INT >= 29
                            ? android.provider.MediaStore.VOLUME_EXTERNAL_PRIMARY
                            : "external");
            deleted = cr.delete(uri, selection, null);
            ret.put("success", true);
        } catch (Exception e) {
            android.util.Log.e(TAG, "deleteAllMedia failed", e);
            ret.put("success", false);
        }
        ret.put("deleted", deleted);
        call.resolve(ret);
    }

    /** РћС‚РєСЂС‹С‚СЊ С„Р°Р№Р» РІ СЃРёСЃС‚РµРјРЅРѕРј РїСЂРёР»РѕР¶РµРЅРёРё (РіР°Р»РµСЂРµСЏ/РїР»РµРµСЂ) */
    @PluginMethod
    public void openMedia(PluginCall call) {
        Long id = mediaId(call);
        String type = call.getString("type", "photo");
        JSObject ret = new JSObject();
        ret.put("success", false);
        if (id == null) { call.resolve(ret); return; }
        try {
            android.content.ContentResolver cr = getContext().getContentResolver();
            android.net.Uri contentUri = "video".equals(type)
                    ? android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                    : android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
            android.net.Uri uri = android.content.ContentUris.withAppendedId(contentUri, id);
            android.content.Intent view = new android.content.Intent(android.content.Intent.ACTION_VIEW);
            String mime = cr.getType(uri);
            view.setDataAndType(uri, mime != null ? mime : ("video".equals(type) ? "video/mp4" : "image/jpeg"));
            view.addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
            view.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(view);
            ret.put("success", true);
        } catch (Exception e) {
            android.util.Log.e(TAG, "openMedia failed", e);
        }
        call.resolve(ret);
    }

    /** Удалить один файл по id (MediaStore). id парсим сами — JS шлёт Double. */
    @PluginMethod
    public void deleteMedia(PluginCall call) {
        Long id = mediaId(call);
        String type = call.getString("type", "photo");
        JSObject ret = new JSObject();
        ret.put("success", false);
        if (id == null) { call.resolve(ret); return; }
        try {
            android.net.Uri contentUri = "video".equals(type)
                    ? android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                    : android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
            android.net.Uri deleteUri = android.content.ContentUris.withAppendedId(contentUri, id);
            int n = getContext().getContentResolver().delete(deleteUri, null, null);
            ret.put("success", n > 0);
            if (n <= 0) ret.put("error", "Файл не найден (уже удалён?)");
        } catch (Exception e) {
            android.util.Log.e(TAG, "deleteMedia failed", e);
            ret.put("error", e.getMessage());
        }
        call.resolve(ret);
    }

    /** Удалить НЕСКОЛЬКО файлов по списку id: [{id, type}] — надёжнее цепочки одиночных deleteMedia */
    @PluginMethod
    public void deleteMediaMany(PluginCall call) {
        JSObject ret = new JSObject();
        int deleted = 0;
        int failed = 0;
        android.content.ContentResolver cr = getContext().getContentResolver();
        org.json.JSONArray arr = call.getArray("items");
        if (arr == null) { ret.put("deleted", 0); ret.put("failed", 0); call.resolve(ret); return; }
        for (int i = 0; i < arr.length(); i++) {
            try {
                org.json.JSONObject it = arr.getJSONObject(i);
                Object rawId = it.opt("id");
                Long id = null;
                if (rawId instanceof Number) id = ((Number) rawId).longValue();
                else if (rawId != null) {
                    try { id = Long.parseLong(rawId.toString()); } catch (Exception ignored) {}
                }
                String type = it.optString("type", "photo");
                if (id == null) { failed++; continue; }
                android.net.Uri contentUri = "video".equals(type)
                        ? android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                        : android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
                android.net.Uri deleteUri = android.content.ContentUris.withAppendedId(contentUri, id);
                int n = cr.delete(deleteUri, null, null);
                if (n > 0) deleted++; else failed++;
            } catch (Exception e) {
                failed++;
            }
        }
        ret.put("deleted", deleted);
        ret.put("failed", failed);
        call.resolve(ret);
    }

    /** Кроп фото: читает оригинал, обрезает по прямоугольнику (доли 0..1),
     *  сохраняет как НОВЫЙ файл в Pictures/KAS-detector. */
    @PluginMethod
    public void cropPhoto(PluginCall call) {
        Long id = mediaId(call);
        Double rx = call.getDouble("x");
        Double ry = call.getDouble("y");
        Double rw = call.getDouble("w");
        Double rh = call.getDouble("h");
        JSObject ret = new JSObject();
        ret.put("success", false);
        if (id == null || rx == null || ry == null || rw == null || rh == null) {
            ret.put("error", "Некорректные параметры кропа");
            call.resolve(ret);
            return;
        }        try {
            android.content.ContentResolver cr = getContext().getContentResolver();
            android.net.Uri uri = android.content.ContentUris.withAppendedId(
                    android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id);

            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            try (java.io.InputStream in = cr.openInputStream(uri)) {
                android.graphics.BitmapFactory.decodeStream(in, null, o);
            }
            int scale = 1;
            if (o.outWidth > 0) {
                while (o.outWidth / scale > 2400 || o.outHeight / scale > 2400) scale *= 2;
            }
            android.graphics.BitmapFactory.Options o2 = new android.graphics.BitmapFactory.Options();
            o2.inSampleSize = scale;
            android.graphics.Bitmap full;
            try (java.io.InputStream in = cr.openInputStream(uri)) {
                full = android.graphics.BitmapFactory.decodeStream(in, null, o2);
            }
            if (full == null) {
                ret.put("error", "Не удалось декодировать фото");
                call.resolve(ret);
                return;
            }

            int left = (int) Math.round(rx * full.getWidth());
            int top = (int) Math.round(ry * full.getHeight());
            int w = (int) Math.round(rw * full.getWidth());
            int h = (int) Math.round(rh * full.getHeight());
            left = Math.max(0, Math.min(left, full.getWidth() - 1));
            top = Math.max(0, Math.min(top, full.getHeight() - 1));
            w = Math.max(1, Math.min(w, full.getWidth() - left));
            h = Math.max(1, Math.min(h, full.getHeight() - top));
            android.graphics.Bitmap cropped = android.graphics.Bitmap.createBitmap(full, left, top, w, h);
            if (cropped != full) full.recycle();

            android.content.ContentValues cv = new android.content.ContentValues();
            cv.put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, "crop_" + MediaSaver.timestamp() + ".jpg");
            cv.put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
            cv.put(android.provider.MediaStore.Images.Media.RELATIVE_PATH,
                    android.os.Environment.DIRECTORY_PICTURES + "/KAS-detector");
            android.net.Uri out = cr.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
            if (out == null) {
                cropped.recycle();
                ret.put("error", "Не удалось создать файл");
                call.resolve(ret);
                return;
            }
            try (java.io.OutputStream os = cr.openOutputStream(out)) {
                cropped.compress(android.graphics.Bitmap.CompressFormat.JPEG, 92, os);
            }
            cropped.recycle();
            ret.put("success", true);
            ret.put("uri", out.toString());
        } catch (Exception e) {
            ret.put("error", "cropPhoto: " + e.getMessage());
            android.util.Log.e(TAG, "cropPhoto failed", e);
        }
        call.resolve(ret);
    }
}
