package com.kas.motiondetector;

import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Сохранение медиафайлов в общую медиатеку телефона (Movies/KAS-detector, Pictures/KAS-detector).
 * На Android 10+ используется MediaStore — не требует разрешений на хранение.
 */
public final class MediaSaver {

    private static final String TAG = "MediaSaver";
    private static final String VIDEO_DIR = "KAS-detector";
    private static final String PHOTO_DIR = "KAS-detector";

    private MediaSaver() {}

    public static String timestamp() {
        return new SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(new Date());
    }

    /** URI для нового видео в Movies/KAS-detector */
    public static Uri newVideoUri(Context ctx) {
        ContentValues cv = new ContentValues();
        cv.put(MediaStore.Video.Media.DISPLAY_NAME, "motion_" + timestamp() + ".mp4");
        cv.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
        cv.put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/" + VIDEO_DIR);
        return ctx.getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cv);
    }

    /** URI для нового фото в Pictures/KAS-detector */
    public static Uri newPhotoUri(Context ctx) {
        ContentValues cv = new ContentValues();
        cv.put(MediaStore.Images.Media.DISPLAY_NAME, "motion_" + timestamp() + ".jpg");
        cv.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
        cv.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/" + PHOTO_DIR);
        return ctx.getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
    }

    /** Файл видео для старых устройств (до Android 10) */
    public static File legacyVideoFile() throws IOException {
        File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), VIDEO_DIR);
        if (!dir.exists()) dir.mkdirs();
        File f = new File(dir, "motion_" + timestamp() + ".mp4");
        f.createNewFile();
        return f;
    }

    /** Файл фото для старых устройств (до Android 10) */
    public static File legacyPhotoFile() throws IOException {
        File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), PHOTO_DIR);
        if (!dir.exists()) dir.mkdirs();
        File f = new File(dir, "motion_" + timestamp() + ".jpg");
        f.createNewFile();
        return f;
    }
}
