package com.dsh.shakeskip;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;

/**
 * 前台保活服务 + 摇动检测：Android 9+ 不允许后台应用接收加速度传感器事件，
 * 必须让进程处于前台服务状态。摇动监听直接放在这里，不再依赖无障碍服务
 * 是否已连接、屏幕开关广播是否收到。
 */
public class ShakeKeepAliveService extends Service {
    static final String CHANNEL_ID = "shakeskip_running";
    private static final int NOTIFY_ID = 1001;

    private SharedPreferences prefs;
    private SensorManager sensorManager;
    private Sensor accelerometer;
    private ShakeDetector detector;
    private boolean sensorRegistered;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final SharedPreferences.OnSharedPreferenceChangeListener prefListener =
            new SharedPreferences.OnSharedPreferenceChangeListener() {
                @Override
                public void onSharedPreferenceChanged(SharedPreferences sharedPreferences,
                                                      String key) {
                    applyPrefs();
                }
            };

    static void start(Context context) {
        try {
            Intent intent = new Intent(context, ShakeKeepAliveService.class);
            if (Build.VERSION.SDK_INT >= 26) {
                context.startForegroundService(intent);
            } else {
                context.startService(intent);
            }
        } catch (Exception ignored) {
            // 系统不允许从后台启动时，用户下次打开应用会再次尝试
        }
    }

    static void stop(Context context) {
        try {
            context.stopService(new Intent(context, ShakeKeepAliveService.class));
        } catch (Exception ignored) {
            // 服务未运行
        }
    }

    static boolean isAccessibilityEnabled(Context context) {
        String enabled = Settings.Secure.getString(context.getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (TextUtils.isEmpty(enabled)) {
            return false;
        }
        ComponentName component = new ComponentName(context, ShakeAccessibilityService.class);
        String full = component.flattenToString();
        String shortName = component.flattenToShortString();
        for (String part : enabled.split(":")) {
            if (part.equalsIgnoreCase(full) || part.equalsIgnoreCase(shortName)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createChannel();
        prefs = getSharedPreferences(Prefs.NAME, MODE_PRIVATE);
        prefs.registerOnSharedPreferenceChangeListener(prefListener);
        sensorManager = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
        accelerometer = sensorManager == null
                ? null
                : sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        detector = new ShakeDetector(new ShakeDetector.Listener() {
            @Override
            public void onShake(float magnitude) {
                ShakeRouter.onShake(magnitude);
            }
        });
        applyPrefs();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        try {
            Notification notification = buildNotification();
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIFY_ID, notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(NOTIFY_ID, notification);
            }
        } catch (Exception e) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (!isAccessibilityEnabled(this)) {
            // 无障碍服务已关闭，不需要继续占着通知和传感器
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }
        registerSensor();
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        unregisterSensor();
        if (prefs != null) {
            prefs.unregisterOnSharedPreferenceChangeListener(prefListener);
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void applyPrefs() {
        if (prefs != null && detector != null) {
            detector.setThreshold(Prefs.THRESHOLDS[Prefs.getSensitivity(prefs)]);
        }
    }

    private void registerSensor() {
        if (sensorRegistered || sensorManager == null
                || accelerometer == null || detector == null) {
            return;
        }
        detector.reset();
        sensorRegistered = sensorManager.registerListener(
                detector, accelerometer, SensorManager.SENSOR_DELAY_UI, handler);
    }

    private void unregisterSensor() {
        if (sensorRegistered && sensorManager != null && detector != null) {
            sensorManager.unregisterListener(detector);
        }
        sensorRegistered = false;
    }

    private Notification buildNotification() {
        Intent open = new Intent(this, MainActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent contentIntent = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("摇一摇")
                .setContentText("摇动监听运行中，摇一摇即可跳过广告")
                .setContentIntent(contentIntent)
                .setOngoing(true)
                .setCategory(Notification.CATEGORY_SERVICE)
                .setShowWhen(false)
                .build();
    }

    private void createChannel() {
        NotificationManager manager =
                (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) {
            return;
        }
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID, "后台摇动监听", NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("保持摇一摇监听在其他应用里也能工作");
        channel.setShowBadge(false);
        manager.createNotificationChannel(channel);
    }
}
