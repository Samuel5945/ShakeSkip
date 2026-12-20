package com.dsh.shakeskip;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 把摇动诊断记录写到 下载/DSH-Go/shakeskip-diag.txt。
 * 由选项里的「摇一摇时导出诊断记录」开关控制（默认开启）。
 */
final class DiagExporter {
    static final String KEY_ENABLED = "shake_diag_export";
    private static final String FILE_NAME = "shakeskip-diag.txt";
    private static final String EXPORT_PREFS = "shakeskip_export";
    private static final String EXPORT_URI = "uri";
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();

    private DiagExporter() { }

    static void export(Context context, String content) {
        if (context == null || content == null) {
            return;
        }
        final Context app = context.getApplicationContext();
        final String text = content;
        EXECUTOR.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    write(app, text);
                } catch (Exception ignored) {
                    // 导出失败不影响跳过功能
                }
            }
        });
    }

    private static void write(Context context, String content) throws Exception {
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
        if (Build.VERSION.SDK_INT >= 29) {
            ContentResolver resolver = context.getContentResolver();
            SharedPreferences meta = context.getSharedPreferences(
                    EXPORT_PREFS, Context.MODE_PRIVATE);
            String saved = meta.getString(EXPORT_URI, null);
            if (saved != null) {
                try {
                    Uri uri = Uri.parse(saved);
                    try (OutputStream os = resolver.openOutputStream(uri, "wt")) {
                        if (os != null) {
                            os.write(bytes);
                            return;
                        }
                    }
                } catch (Exception ignored) {
                    // 文件被删除或 URI 失效，重新插入
                }
            }
            ContentValues values = new ContentValues();
            values.put(MediaStore.MediaColumns.DISPLAY_NAME, FILE_NAME);
            values.put(MediaStore.MediaColumns.MIME_TYPE, "text/plain");
            values.put(MediaStore.MediaColumns.RELATIVE_PATH,
                    Environment.DIRECTORY_DOWNLOADS + "/DSH-Go");
            values.put(MediaStore.MediaColumns.IS_PENDING, 1);
            Uri uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
            if (uri == null) {
                return;
            }
            try (OutputStream os = resolver.openOutputStream(uri)) {
                if (os == null) {
                    return;
                }
                os.write(bytes);
            }
            ContentValues done = new ContentValues();
            done.put(MediaStore.MediaColumns.IS_PENDING, 0);
            resolver.update(uri, done, null, null);
            meta.edit().putString(EXPORT_URI, uri.toString()).apply();
        } else {
            // Android 8/9 需要 WRITE_EXTERNAL_STORAGE；现代设备走上面的 MediaStore 分支
            File dir = new File(Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_DOWNLOADS), "DSH-Go");
            if (!dir.exists() && !dir.mkdirs()) {
                return;
            }
            File file = new File(dir, FILE_NAME);
            try (FileOutputStream os = new FileOutputStream(file)) {
                os.write(bytes);
            }
        }
    }
}
