package com.dsh.shakeskip;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.View;
import android.widget.Button;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.Locale;

public class MainActivity extends Activity
        implements SharedPreferences.OnSharedPreferenceChangeListener {

    private static final long UPDATE_CHECK_INTERVAL_MS = 24L * 60L * 60L * 1000L;

    private SharedPreferences prefs;
    private SensorManager sensorManager;
    private Sensor accelerometer;
    private ShakeDetector testDetector;
    private boolean testRegistered;
    private int testCount;

    private View dot;
    private View dotBg;
    private TextView tvStatus;
    private TextView tvStatusHint;
    private TextView tvSensValue;
    private TextView tvTest;
    private TextView tvTestValue;
    private Button btnEnable;
    private SeekBar seekSens;
    private Switch swVibrate;
    private Switch swClose;
    private Switch swAuto;
    private Switch swDiagExport;
    private TextView tvBattery;
    private Button btnBattery;
    private TextView tvVersion;
    private Button btnCheckUpdate;
    private Button btnQuarkDownload;
    private View howHeader;
    private View howContent;
    private TextView howArrow;
    private boolean updateChecking;
    private boolean updateDownloading;
    private ProgressDialog updateProgressDialog;
    private UpdateManager.ReleaseInfo pendingInstallInfo;

    private final Handler handler = new Handler(Looper.getMainLooper());

    private final Runnable peakTicker = new Runnable() {
        @Override
        public void run() {
            if (testDetector != null && tvTestValue != null) {
                tvTestValue.setText(String.format(Locale.ROOT,
                        "当前晃动强度 %.1f · 触发阈值 %.1f",
                        testDetector.getMagnitude(), testDetector.getThreshold()));
            }
            handler.postDelayed(this, 120);
        }
    };

    private final Runnable resetTestText = new Runnable() {
        @Override
        public void run() {
            if (tvTest != null) {
                tvTest.setText("再摇一次试试，或把灵敏度调高。");
                tvTest.setTextColor(getColor(R.color.text));
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        prefs = Prefs.get(this);
        // v2.2 起不再使用诊断功能，清掉旧版本留下的诊断记录和状态
        prefs.edit()
                .remove("last")
                .remove("time")
                .remove("pkg")
                .remove("last_shake_time")
                .remove("last_shake_source")
                .remove("diag_export")
                .remove("diag_export_v2")
                .remove("keepalive_running")
                .remove("sensor_registered")
                .remove("last_sensor_event")
                .remove("peak_accel")
                .apply();

        dot = findViewById(R.id.dot);
        dotBg = findViewById(R.id.dot_bg);
        tvStatus = findViewById(R.id.tv_status);
        tvStatusHint = findViewById(R.id.tv_status_hint);
        tvSensValue = findViewById(R.id.tv_sens_value);
        tvTest = findViewById(R.id.tv_test);
        tvTestValue = findViewById(R.id.tv_test_value);
        btnEnable = findViewById(R.id.btn_enable);
        seekSens = findViewById(R.id.seek_sens);
        swVibrate = findViewById(R.id.sw_vibrate);
        swClose = findViewById(R.id.sw_close);
        swAuto = findViewById(R.id.sw_auto);
        swDiagExport = findViewById(R.id.sw_diag_export);
        tvBattery = findViewById(R.id.tv_battery);
        btnBattery = findViewById(R.id.btn_battery);
        tvVersion = findViewById(R.id.tv_version);
        btnCheckUpdate = findViewById(R.id.btn_check_update);
        btnQuarkDownload = findViewById(R.id.btn_quark_download);
        howHeader = findViewById(R.id.how_header);
        howContent = findViewById(R.id.how_content);
        howArrow = findViewById(R.id.tv_how_arrow);
        String currentVersion = UpdateManager.currentVersion(this);
        tvVersion.setText(getString(R.string.update_current_version, currentVersion));

        btnEnable.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openAccessibilitySettings();
            }
        });
        btnBattery.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                requestBackgroundPermission();
            }
        });
        btnCheckUpdate.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                checkForUpdates(true);
            }
        });
        btnQuarkDownload.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                UpdateManager.openQuark(MainActivity.this);
            }
        });
        howHeader.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean expand = howContent.getVisibility() != View.VISIBLE;
                howContent.setVisibility(expand ? View.VISIBLE : View.GONE);
                howArrow.setText(expand ? "▼" : "▶");
            }
        });

        seekSens.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int value = progress < 0 ? 0 : (progress > 2 ? 2 : progress);
                tvSensValue.setText(Prefs.sensitivityLabel(value));
                if (testDetector != null) {
                    testDetector.setThreshold(Prefs.THRESHOLDS[value]);
                }
                if (fromUser) {
                    prefs.edit().putInt(Prefs.KEY_SENSITIVITY, value).apply();
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) { }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) { }
        });

        swVibrate.setOnCheckedChangeListener((buttonView, isChecked) ->
                prefs.edit().putBoolean(Prefs.KEY_VIBRATE, isChecked).apply());
        swClose.setOnCheckedChangeListener((buttonView, isChecked) ->
                prefs.edit().putBoolean(Prefs.KEY_CLOSE, isChecked).apply());
        swAuto.setOnCheckedChangeListener((buttonView, isChecked) ->
                prefs.edit().putBoolean(Prefs.KEY_AUTO, isChecked).apply());
        swDiagExport.setOnCheckedChangeListener((buttonView, isChecked) ->
                prefs.edit().putBoolean(DiagExporter.KEY_ENABLED, isChecked).apply());

        sensorManager = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
        accelerometer = sensorManager == null
                ? null
                : sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        if (accelerometer == null) {
            tvTest.setText("这台设备没有可用的加速度传感器，无法通过摇动触发。");
            tvTestValue.setText("加速度传感器不可用");
        } else {
            testDetector = new ShakeDetector(new ShakeDetector.Listener() {
                @Override
                public void onShake(float magnitude) {
                    testCount++;
                    tvTest.setText("已识别到摇动 · 第 " + testCount + " 次");
                    tvTest.setTextColor(getColor(R.color.good));
                    handler.removeCallbacks(resetTestText);
                    handler.postDelayed(resetTestText, 1200);
                }
            });
            testDetector.setThreshold(Prefs.THRESHOLDS[Prefs.getSensitivity(prefs)]);
        }
        prefs.registerOnSharedPreferenceChangeListener(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        bindUiFromPrefs();
        refreshStatus();
        ensureKeepAlive();
        refreshBatteryStatus();
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                refreshStatus();
                refreshBatteryStatus();
            }
        }, 700);
        if (testDetector != null && !testRegistered) {
            testDetector.reset();
            testRegistered = sensorManager.registerListener(
                    testDetector, accelerometer, SensorManager.SENSOR_DELAY_UI);
        }
        handler.removeCallbacks(peakTicker);
        handler.post(peakTicker);
        maybeContinuePendingInstall();
        maybeAutoCheckUpdate();
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(peakTicker);
        handler.removeCallbacks(resetTestText);
        if (testRegistered) {
            sensorManager.unregisterListener(testDetector);
            testRegistered = false;
        }
    }

    @Override
    protected void onDestroy() {
        if (updateProgressDialog != null) {
            updateProgressDialog.dismiss();
            updateProgressDialog = null;
        }
        prefs.unregisterOnSharedPreferenceChangeListener(this);
        super.onDestroy();
    }

    @Override
    public void onSharedPreferenceChanged(SharedPreferences sharedPreferences, String key) {
        bindUiFromPrefs();
    }

    private void bindUiFromPrefs() {
        int sens = Prefs.getSensitivity(prefs);
        if (seekSens.getProgress() != sens) {
            seekSens.setProgress(sens);
        }
        tvSensValue.setText(Prefs.sensitivityLabel(sens));

        boolean vibrate = prefs.getBoolean(Prefs.KEY_VIBRATE, true);
        if (swVibrate.isChecked() != vibrate) {
            swVibrate.setChecked(vibrate);
        }
        boolean close = prefs.getBoolean(Prefs.KEY_CLOSE, true);
        if (swClose.isChecked() != close) {
            swClose.setChecked(close);
        }
        boolean auto = prefs.getBoolean(Prefs.KEY_AUTO, false);
        if (swAuto.isChecked() != auto) {
            swAuto.setChecked(auto);
        }
        boolean diagExport = prefs.getBoolean(DiagExporter.KEY_ENABLED, true);
        if (swDiagExport.isChecked() != diagExport) {
            swDiagExport.setChecked(diagExport);
        }
    }

    private void refreshStatus() {
        boolean on = isAccessibilityEnabled();
        boolean connected = on && ShakeAccessibilityService.getInstance() != null;
        dot.setBackgroundResource(connected ? R.drawable.dot_on : R.drawable.dot_off);
        if (connected) {
            tvStatus.setText(R.string.status_on);
            tvStatusHint.setVisibility(View.GONE);
        } else if (on) {
            tvStatus.setText(R.string.status_on_disconnected);
            tvStatusHint.setText(R.string.hint_disconnected);
            tvStatusHint.setVisibility(View.VISIBLE);
        } else {
            tvStatus.setText(R.string.status_off);
            tvStatusHint.setText(R.string.hint_off);
            tvStatusHint.setVisibility(View.VISIBLE);
        }
    }

    private void ensureKeepAlive() {
        if (!isAccessibilityEnabled()) {
            ShakeKeepAliveService.stop(this);
            return;
        }
        ShakeKeepAliveService.start(this);
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED
                && !prefs.getBoolean("asked_notif", false)) {
            prefs.edit().putBoolean("asked_notif", true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 100);
        }
    }

    private void refreshBatteryStatus() {
        boolean ignoring = isIgnoringBatteryOptimizations();
        tvBattery.setText(ignoring ? R.string.bg_on : R.string.bg_off);
        dotBg.setBackgroundResource(ignoring ? R.drawable.dot_on : R.drawable.dot_off);
    }

    private boolean isIgnoringBatteryOptimizations() {
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            return pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
        } catch (Exception e) {
            return false;
        }
    }

    private void requestBackgroundPermission() {
        try {
            Intent intent;
            if (isIgnoringBatteryOptimizations()) {
                intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            } else {
                intent = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            }
            intent.setData(Uri.parse("package:" + getPackageName()));
            startActivity(intent);
        } catch (Exception e) {
            try {
                Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                intent.setData(Uri.parse("package:" + getPackageName()));
                startActivity(intent);
            } catch (Exception ignored) {
                // 系统设置不可用
            }
        }
    }

    private boolean isAccessibilityEnabled() {
        String enabled = Settings.Secure.getString(getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (TextUtils.isEmpty(enabled)) {
            return false;
        }
        ComponentName component = new ComponentName(this, ShakeAccessibilityService.class);
        String full = component.flattenToString();
        String shortName = component.flattenToShortString();
        for (String part : enabled.split(":")) {
            if (part.equalsIgnoreCase(full) || part.equalsIgnoreCase(shortName)) {
                return true;
            }
        }
        return false;
    }

    private void maybeAutoCheckUpdate() {
        if (updateChecking || updateDownloading) {
            return;
        }
        long now = System.currentTimeMillis();
        long last = prefs.getLong(Prefs.KEY_LAST_UPDATE_CHECK, 0L);
        if (last <= 0L || now - last >= UPDATE_CHECK_INTERVAL_MS) {
            checkForUpdates(false);
        }
    }

    private void maybeContinuePendingInstall() {
        if (pendingInstallInfo == null || updateDownloading) {
            return;
        }
        UpdateManager.ReleaseInfo info = pendingInstallInfo;
        pendingInstallInfo = null;
        if (UpdateManager.canRequestInstall(this)) {
            startDownload(info);
        }
    }

    private void checkForUpdates(final boolean manual) {
        if (updateChecking || updateDownloading) {
            if (manual) {
                Toast.makeText(this, R.string.update_checking, Toast.LENGTH_SHORT).show();
            }
            return;
        }
        updateChecking = true;
        prefs.edit().putLong(Prefs.KEY_LAST_UPDATE_CHECK,
                System.currentTimeMillis()).apply();
        if (manual) {
            Toast.makeText(this, R.string.update_checking, Toast.LENGTH_SHORT).show();
        }
        final String current = UpdateManager.currentVersion(this);
        UpdateManager.checkLatest(this, new UpdateManager.VersionCallback() {
            @Override
            public void onSuccess(UpdateManager.ReleaseInfo info) {
                updateChecking = false;
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (VersionUtil.isNewer(info.version, current)) {
                    showUpdateDialog(info);
                } else if (manual) {
                    showMessage(R.string.update_latest_title,
                            getString(R.string.update_latest_message, current));
                }
            }

            @Override
            public void onError(String message) {
                updateChecking = false;
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (manual) {
                    showQuarkFallback(R.string.update_check_failed_title,
                            getString(R.string.update_check_failed_message, message));
                }
            }
        });
    }

    private void showUpdateDialog(final UpdateManager.ReleaseInfo info) {
        final String current = UpdateManager.currentVersion(this);
        if ((info.apkUrl == null || info.apkUrl.isEmpty())
                && (info.apkFallbackUrl == null || info.apkFallbackUrl.isEmpty())) {
            showQuarkFallback(R.string.update_no_apk_title,
                    getString(R.string.update_no_apk_message));
            return;
        }
        String notes = info.body == null ? "" : info.body.trim();
        if (notes.length() > 700) {
            notes = notes.substring(0, 700) + "…";
        }
        if (notes.isEmpty()) {
            notes = getString(R.string.update_no_notes);
        }
        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.update_found_title, info.version))
                .setMessage(getString(R.string.update_found_message, current, notes))
                .setPositiveButton(R.string.update_github_download,
                        (dialog, which) -> requestInstallPermission(info))
                .setNegativeButton(R.string.update_quark,
                        (dialog, which) -> UpdateManager.openQuark(this))
                .setNeutralButton(R.string.update_cancel, null)
                .show();
    }

    private void requestInstallPermission(final UpdateManager.ReleaseInfo info) {
        if (UpdateManager.canRequestInstall(this)) {
            startDownload(info);
            return;
        }
        pendingInstallInfo = info;
        new AlertDialog.Builder(this)
                .setTitle(R.string.update_permission_title)
                .setMessage(R.string.update_permission_message)
                .setPositiveButton(R.string.update_permission_go,
                        (dialog, which) -> UpdateManager.openInstallPermissionSettings(this))
                .setNegativeButton(R.string.update_cancel,
                        (dialog, which) -> pendingInstallInfo = null)
                .show();
    }

    private void startDownload(final UpdateManager.ReleaseInfo info) {
        if (updateDownloading || info == null
                || ((info.apkUrl == null || info.apkUrl.isEmpty())
                && (info.apkFallbackUrl == null || info.apkFallbackUrl.isEmpty()))) {
            return;
        }
        updateDownloading = true;
        final ProgressDialog progress = new ProgressDialog(this);
        progress.setMessage(getString(R.string.update_downloading));
        progress.setIndeterminate(true);
        progress.setCancelable(false);
        progress.show();
        updateProgressDialog = progress;
        UpdateManager.downloadApk(this, info.apkUrl, info.apkFallbackUrl,
                new UpdateManager.DownloadCallback() {
            @Override
            public void onProgress(int percent) {
                if (progress.isShowing() && !isFinishing()) {
                    progress.setMessage(getString(
                            R.string.update_downloading_progress, percent));
                }
            }

            @Override
            public void onSuccess(File apkFile) {
                updateDownloading = false;
                if (progress.isShowing()) {
                    progress.dismiss();
                }
                updateProgressDialog = null;
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                try {
                    UpdateManager.installApk(MainActivity.this, apkFile);
                    Toast.makeText(MainActivity.this, R.string.update_install_started,
                            Toast.LENGTH_SHORT).show();
                } catch (Exception e) {
                    String message = e.getMessage() == null
                            ? getString(R.string.update_unknown_error) : e.getMessage();
                    showQuarkFallback(R.string.update_install_failed_title,
                            getString(R.string.update_install_failed_message, message));
                }
            }

            @Override
            public void onError(String message) {
                updateDownloading = false;
                if (progress.isShowing()) {
                    progress.dismiss();
                }
                updateProgressDialog = null;
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                showQuarkFallback(R.string.update_download_failed_title,
                        getString(R.string.update_download_failed_message, message));
            }
        });
    }

    private void showMessage(int titleRes, String message) {
        new AlertDialog.Builder(this)
                .setTitle(titleRes)
                .setMessage(message)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private void showQuarkFallback(int titleRes, String message) {
        new AlertDialog.Builder(this)
                .setTitle(titleRes)
                .setMessage(message)
                .setPositiveButton(R.string.update_quark,
                        (dialog, which) -> UpdateManager.openQuark(this))
                .setNegativeButton(R.string.update_cancel, null)
                .show();
    }

    private void openAccessibilitySettings() {
        try {
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_SETTINGS));
            } catch (Exception ignored) {
                // 系统设置不可用，界面上的说明仍然可以查看
            }
        }
    }
}
