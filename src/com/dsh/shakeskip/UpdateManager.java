package com.dsh.shakeskip;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** GitHub Release 更新检查、APK 下载和系统安装。 */
final class UpdateManager {
    static final String REPO = "Samuel5945/ShakeSkip";
    static final String QUARK_URL = "https://pan.quark.cn/s/cec3a2197bbf";
    private static final String API_URL =
            "https://api.github.com/repos/" + REPO + "/releases/latest";
    private static final String USER_AGENT = "ShakeSkip-Updater";
    private static final int CONNECT_TIMEOUT_MS = 15000;
    private static final int READ_TIMEOUT_MS = 30000;
    private static final long MAX_APK_BYTES = 80L * 1024L * 1024L;
    private static final int INSTALL_REQUEST_CODE = 0x534B;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private UpdateManager() { }

    interface VersionCallback {
        void onSuccess(ReleaseInfo info);
        void onError(String message);
    }

    interface DownloadCallback {
        void onProgress(int percent);
        void onSuccess(File apkFile);
        void onError(String message);
    }

    static final class ReleaseInfo {
        final String tagName;
        final String version;
        final String apkUrl;
        final String apkName;
        final String htmlUrl;
        final String body;

        ReleaseInfo(String tagName, String version, String apkUrl, String apkName,
                    String htmlUrl, String body) {
            this.tagName = tagName;
            this.version = version;
            this.apkUrl = apkUrl;
            this.apkName = apkName;
            this.htmlUrl = htmlUrl;
            this.body = body;
        }
    }

    static String currentVersion(Context context) {
        try {
            PackageInfo info = context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0);
            return info.versionName == null ? "" : info.versionName;
        } catch (Exception e) {
            return "";
        }
    }

    static boolean canRequestInstall(Context context) {
        if (Build.VERSION.SDK_INT < 26) {
            return true;
        }
        try {
            return context.getPackageManager().canRequestPackageInstalls();
        } catch (Exception e) {
            return false;
        }
    }

    static void openInstallPermissionSettings(Activity activity) {
        try {
            Intent intent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + activity.getPackageName()));
            activity.startActivity(intent);
        } catch (Exception e) {
            try {
                Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + activity.getPackageName()));
                activity.startActivity(intent);
            } catch (Exception ignored) {
                // 系统设置不可用
            }
        }
    }

    static void openQuark(Activity activity) {
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(QUARK_URL)));
        } catch (Exception e) {
            Toast.makeText(activity, R.string.update_quark_open_failed,
                    Toast.LENGTH_SHORT).show();
        }
    }

    /** 读取 GitHub 最新 Release。回调在主线程。 */
    static void checkLatest(final Context context, final VersionCallback callback) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                HttpURLConnection connection = null;
                try {
                    connection = openConnection(API_URL, "application/vnd.github+json");
                    int code = connection.getResponseCode();
                    if (code == 404) {
                        postError(callback, "GitHub 上还没有找到这个项目的 Release");
                        return;
                    }
                    if (code != 200) {
                        postError(callback, "无法访问 GitHub（HTTP " + code + "）");
                        return;
                    }
                    String text;
                    try (InputStream in = connection.getInputStream()) {
                        text = readText(in);
                    }
                    JSONObject json = new JSONObject(text);
                    String tagName = json.optString("tag_name", "");
                    String apkUrl = "";
                    String apkName = "";
                    JSONArray assets = json.optJSONArray("assets");
                    if (assets != null) {
                        for (int i = 0; i < assets.length(); i++) {
                            JSONObject asset = assets.optJSONObject(i);
                            if (asset == null) {
                                continue;
                            }
                            String name = asset.optString("name", "");
                            String assetUrl = asset.optString("browser_download_url", "");
                            if (assetUrl.length() > 0 && name.toLowerCase().endsWith(".apk")) {
                                apkName = name;
                                apkUrl = assetUrl;
                                break;
                            }
                        }
                    }
                    ReleaseInfo info = new ReleaseInfo(
                            tagName,
                            VersionUtil.normalizeVersion(tagName),
                            apkUrl,
                            apkName,
                            json.optString("html_url", ""),
                            json.optString("body", ""));
                    postSuccess(callback, info);
                } catch (Exception e) {
                    postError(callback, "无法连接 GitHub，或返回的数据格式不正确");
                } finally {
                    if (connection != null) {
                        connection.disconnect();
                    }
                }
            }
        }, "update-check").start();
    }

    /** 下载 Release 里的 APK 到应用缓存目录。回调在主线程。 */
    static void downloadApk(final Context context, final String apkUrl,
                            final DownloadCallback callback) {
        final Context app = context.getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                final File part = new File(app.getCacheDir(), "update.apk.part");
                final File target = new File(app.getCacheDir(), "update.apk");
                HttpURLConnection connection = null;
                try {
                    //noinspection ResultOfMethodCallIgnored
                    part.delete();
                    //noinspection ResultOfMethodCallIgnored
                    target.delete();
                    connection = openConnection(apkUrl, "application/octet-stream");
                    int code = connection.getResponseCode();
                    if (code < 200 || code >= 300) {
                        postDownloadError(callback, "GitHub 返回 HTTP " + code);
                        return;
                    }
                    long total = connection.getContentLengthLong();
                    if (total > MAX_APK_BYTES) {
                        postDownloadError(callback, "安装包过大");
                        return;
                    }
                    long done = 0;
                    int lastPercent = -1;
                    try (InputStream in = connection.getInputStream();
                         OutputStream out = new FileOutputStream(part)) {
                        byte[] buffer = new byte[8192];
                        int n;
                        while ((n = in.read(buffer)) > 0) {
                            out.write(buffer, 0, n);
                            done += n;
                            if (done > MAX_APK_BYTES) {
                                throw new Exception("安装包过大");
                            }
                            if (total > 0) {
                                int percent = (int) Math.min(100L, done * 100L / total);
                                if (percent != lastPercent) {
                                    lastPercent = percent;
                                    postProgress(callback, percent);
                                }
                            }
                        }
                    }
                    if (total > 0 && done != total) {
                        postDownloadError(callback, "下载不完整");
                        return;
                    }
                    if (done <= 0) {
                        postDownloadError(callback, "下载结果为空");
                        return;
                    }
                    PackageManager pm = app.getPackageManager();
                    PackageInfo archive = pm.getPackageArchiveInfo(
                            part.getAbsolutePath(), 0);
                    if (archive == null || !app.getPackageName().equals(archive.packageName)) {
                        postDownloadError(callback, "下载的文件不是本应用的安装包");
                        return;
                    }
                    PackageInfo installed = pm.getPackageInfo(app.getPackageName(), 0);
                    if (archive.versionCode <= installed.versionCode) {
                        postDownloadError(callback, "下载的安装包版本没有更新");
                        return;
                    }
                    if (!part.renameTo(target)) {
                        postDownloadError(callback, "无法保存下载的安装包");
                        return;
                    }
                    postDownloadSuccess(callback, target);
                } catch (Exception e) {
                    //noinspection ResultOfMethodCallIgnored
                    part.delete();
                    postDownloadError(callback, e.getMessage() == null
                            ? "网络错误" : e.getMessage());
                } finally {
                    if (connection != null) {
                        connection.disconnect();
                    }
                }
            }
        }, "update-download").start();
    }

    /** 用 PackageInstaller 安装已下载的 APK；系统会显示确认界面。 */
    static void installApk(Context context, File apkFile) throws Exception {
        Context app = context.getApplicationContext();
        PackageInstaller installer = app.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params =
                new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(app.getPackageName());
        params.setSize(apkFile.length());
        int sessionId = installer.createSession(params);
        PackageInstaller.Session session = null;
        try {
            session = installer.openSession(sessionId);
            try (InputStream in = new FileInputStream(apkFile);
                 OutputStream out = session.openWrite("base.apk", 0, apkFile.length())) {
                byte[] buffer = new byte[8192];
                int n;
                while ((n = in.read(buffer)) > 0) {
                    out.write(buffer, 0, n);
                }
                session.fsync(out);
            }
            Intent intent = new Intent(app, InstallResultReceiver.class);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 31) {
                flags |= PendingIntent.FLAG_MUTABLE;
            }
            PendingIntent result = PendingIntent.getBroadcast(
                    app, INSTALL_REQUEST_CODE, intent, flags);
            session.commit(result.getIntentSender());
        } catch (Exception e) {
            try {
                installer.abandonSession(sessionId);
            } catch (Exception ignored) {
                // 会话可能已经结束
            }
            throw e;
        } finally {
            if (session != null) {
                try {
                    session.close();
                } catch (Exception ignored) {
                    // 会话可能已经结束
                }
            }
        }
    }

    private static String readText(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int n;
        while ((n = in.read(buffer)) > 0) {
            out.write(buffer, 0, n);
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    /**
     * GitHub 的 Release 附件会 302 到 objects.githubusercontent.com。
     * 手动跟随 HTTPS 重定向，避免不同 Android 版本的 HttpURLConnection 行为差异。
     */
    private static HttpURLConnection openConnection(String urlString, String accept)
            throws Exception {
        String current = urlString;
        for (int redirect = 0; redirect < 5; redirect++) {
            HttpURLConnection connection =
                    (HttpURLConnection) new URL(current).openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setRequestProperty("User-Agent", USER_AGENT);
            connection.setRequestProperty("Accept", accept);
            connection.setUseCaches(false);
            int code = connection.getResponseCode();
            if (code == 301 || code == 302 || code == 303
                    || code == 307 || code == 308) {
                String location = connection.getHeaderField("Location");
                connection.disconnect();
                if (location == null || location.isEmpty()) {
                    throw new Exception("GitHub 返回了空的重定向地址");
                }
                URL next = new URL(new URL(current), location);
                if (!"https".equalsIgnoreCase(next.getProtocol())) {
                    throw new Exception("GitHub 返回了非 HTTPS 的重定向");
                }
                current = next.toString();
                continue;
            }
            return connection;
        }
        throw new Exception("GitHub 重定向次数过多");
    }

    private static void postSuccess(final VersionCallback callback, final ReleaseInfo info) {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                callback.onSuccess(info);
            }
        });
    }

    private static void postError(final VersionCallback callback, final String message) {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                callback.onError(message);
            }
        });
    }

    private static void postProgress(final DownloadCallback callback, final int percent) {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                callback.onProgress(percent);
            }
        });
    }

    private static void postDownloadSuccess(final DownloadCallback callback, final File apkFile) {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                callback.onSuccess(apkFile);
            }
        });
    }

    private static void postDownloadError(final DownloadCallback callback, final String message) {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                callback.onError(message);
            }
        });
    }
}
