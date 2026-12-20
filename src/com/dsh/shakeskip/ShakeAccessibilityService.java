package com.dsh.shakeskip;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.view.WindowManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Path;
import android.graphics.Rect;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayDeque;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 无障碍服务：监听摇一摇（或自动模式），扫描当前窗口里的"跳过 / Skip"
 * 按钮并点击。找不到时，可选的兜底是点击屏幕右上角的"关闭 / ×"。
 *
 * 屏幕内容只在内存中用于匹配；选项开启时，手动摇动会把控件摘要诊断写到本机。
 * 不联网、不上传。
 */
public class ShakeAccessibilityService extends AccessibilityService {

    /** 摇动后按钮可能稍晚出现，按这些时间点重试（毫秒）。 */
    private static final long[] SCAN_DELAYS = {0L, 250L, 600L, 1000L, 1500L, 2200L};
    private static final long AUTO_SCAN_MIN_INTERVAL_MS = 700L;
    /** 单个窗口的扫描时间上限；多个窗口合计不超过 700 ms。 */
    private static final long SCAN_TIME_BUDGET_MS = 300L;
    private static final long SCAN_TOTAL_TIME_BUDGET_MS = 700L;
    private static final int MAX_NODES = 4000;
    private static final int MAX_DEPTH = 60;
    /** 自动模式只在重新进入应用后的 10 秒内生效（参考 GKD 开屏规则的 matchTime）。 */
    private static final long AUTO_SPLASH_WINDOW_MS = 10000L;
    /** 每次重新进入应用最多自动点击 1 次（参考 GKD 开屏规则的 actionMaximum）。 */
    private static final int AUTO_MAX_CLICKS = 1;
    private static final int MAX_DIAG_CHARS = 250000;
    private static final String COOLAPK_PACKAGE = "com.coolapk.market";
    private static final String COOLAPK_SPLASH_ACTIVITY =
            "com.coolapk.market.view.splash.SplashAdActivity";
    /** 从用户截图量出的酷安开屏「跳过」圆圈中心（相对于整屏）。 */
    private static final float COOLAPK_SKIP_X_RATIO = 0.898f;
    private static final float COOLAPK_SKIP_Y_RATIO = 0.150f;

    private final Handler handler = new Handler(Looper.getMainLooper());

    private static volatile ShakeAccessibilityService sInstance;
    private SharedPreferences prefs;
    private SensorManager sensorManager;
    private Sensor accelerometer;
    private ShakeDetector detector;
    private boolean sensorRegistered;
    private SplashRuleEngine appRules;

    private boolean vibrateOnSkip = true;
    private boolean clickClose = true;
    private boolean autoSkip = false;
    /** 桌面、系统界面等不参与扫描的包名（自动模式尤其不能在这里乱点）。 */
    private final Set<String> ignoredPackages = new HashSet<>();

    private int scanToken;
    private boolean scanPending;
    private long lastAutoScan;
    private String foregroundPackage = "";
    private String foregroundActivity = "";
    private long appEnteredAt;
    private int autoClickCount;
    /** 本次进入应用后是否见过支付/密码等敏感页面；见过就整个会话不再点击。 */
    private boolean foregroundPaymentContext;
    /** 摇一摇诊断导出（选项开关，默认开启）。 */
    private boolean diagExportEnabled = true;
    private StringBuilder diagRecord;
    private long diagTime;
    private String diagPackage = "";
    private String diagClickInfo;

    private final SharedPreferences.OnSharedPreferenceChangeListener prefListener =
            new SharedPreferences.OnSharedPreferenceChangeListener() {
                @Override
                public void onSharedPreferenceChanged(SharedPreferences sharedPreferences, String key) {
                    applyPrefs();
                }
            };

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        sInstance = this;
        prefs = Prefs.get(this);
        prefs.registerOnSharedPreferenceChangeListener(prefListener);
        sensorManager = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
        accelerometer = sensorManager == null
                ? null
                : sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        detector = new ShakeDetector(new ShakeDetector.Listener() {
            @Override
            public void onShake(float magnitude) {
                // 兜底：前台服务如果被单独停掉，无障碍服务仍能尝试检测
                ShakeRouter.onShake(magnitude);
            }
        });
        applyPrefs();
        buildIgnoredPackages();
        appRules = SplashRuleEngine.load(this);
        registerFallbackSensor();
        // 摇动检测已迁到前台保活服务 ShakeKeepAliveService；这里只负责扫描和点击
        // 尝试拉起前台保活服务（Android 12+ 从后台启动可能被拒，打开应用时再补）
        ShakeKeepAliveService.start(this);
    }

    static ShakeAccessibilityService getInstance() {
        return sInstance;
    }

    /** 前台保活服务检测到摇动后调用。 */
    void onShakeDetected(float magnitude) {
        scheduleScan(true);
    }

    @Override
    public boolean onUnbind(Intent intent) {
        stopEverything();
        if (!ShakeKeepAliveService.isAccessibilityEnabled(this)) {
            ShakeKeepAliveService.stop(this);
        }
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        stopEverything();
        super.onDestroy();
    }

    private void stopEverything() {
        handler.removeCallbacksAndMessages(null);
        scanToken++;
        scanPending = false;
        if (sensorRegistered && sensorManager != null && detector != null) {
            sensorManager.unregisterListener(detector);
        }
        sensorRegistered = false;
        if (sInstance == this) {
            sInstance = null;
        }
    }

    private void applyPrefs() {
        if (prefs == null) {
            return;
        }
        vibrateOnSkip = prefs.getBoolean(Prefs.KEY_VIBRATE, true);
        clickClose = prefs.getBoolean(Prefs.KEY_CLOSE, true);
        autoSkip = prefs.getBoolean(Prefs.KEY_AUTO, false);
        diagExportEnabled = prefs.getBoolean(DiagExporter.KEY_ENABLED, true);
        if (detector != null) {
            detector.setThreshold(Prefs.THRESHOLDS[Prefs.getSensitivity(prefs)]);
        }
    }

    private void registerFallbackSensor() {
        if (sensorRegistered || sensorManager == null
                || accelerometer == null || detector == null) {
            return;
        }
        detector.reset();
        sensorRegistered = sensorManager.registerListener(
                detector, accelerometer, SensorManager.SENSOR_DELAY_UI, handler);
    }

    private void buildIgnoredPackages() {
        ignoredPackages.clear();
        ignoredPackages.add(getPackageName());
        ignoredPackages.add("android");
        ignoredPackages.add("com.android.systemui");
        ignoredPackages.add("com.android.settings");
        try {
            PackageManager pm = getPackageManager();
            Intent home = new Intent(Intent.ACTION_MAIN);
            home.addCategory(Intent.CATEGORY_HOME);
            List<ResolveInfo> launchers = pm.queryIntentActivities(home, PackageManager.MATCH_DEFAULT_ONLY);
            if (launchers != null) {
                for (ResolveInfo info : launchers) {
                    if (info != null && info.activityInfo != null
                            && info.activityInfo.packageName != null) {
                        ignoredPackages.add(info.activityInfo.packageName);
                    }
                }
            }
        } catch (Exception ignored) {
            // 取不到桌面包名时仍会依赖标签收紧来避免误点
        }
    }

    // ---------------------------------------------------------------- 事件

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) {
            return;
        }
        int type = event.getEventType();
        CharSequence pkg = event.getPackageName();
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            trackForeground(event);
        }
        if (!autoSkip) {
            return;
        }
        if (type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                && type != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            return;
        }
        if (pkg == null || getPackageName().contentEquals(pkg)) {
            return;
        }
        long now = SystemClock.uptimeMillis();
        if (now - lastAutoScan < AUTO_SCAN_MIN_INTERVAL_MS) {
            return;
        }
        lastAutoScan = now;
        scheduleScan(false);
    }

    /**
     * 跟踪“重新进入应用”的时刻和当前页面。
     * 只认 TYPE_APPLICATION 窗口的状态变化，避免输入法、系统栏、无障碍悬浮窗
     * 的窗口事件把开屏时间窗反复重置。同一应用内换 Activity 不重置时间窗，
     * 对应 GKD 的 resetMatch: 'app'。
     */
    private void trackForeground(AccessibilityEvent event) {
        CharSequence pkgCs = event.getPackageName();
        if (pkgCs == null) {
            return;
        }
        String pkg = pkgCs.toString();
        if (!isApplicationWindowEvent(event, pkg)) {
            return;
        }
        CharSequence clsCs = event.getClassName();
        String activity = clsCs == null ? "" : clsCs.toString();
        long now = SystemClock.uptimeMillis();
        if (!pkg.equals(foregroundPackage)) {
            foregroundPackage = pkg;
            appEnteredAt = now;
            autoClickCount = 0;
            foregroundPaymentContext = false;
        }
        foregroundActivity = activity;
        if (SkipMatcher.isPaymentContext(pkg, activity, "")) {
            foregroundPaymentContext = true;
        }
    }

    private boolean isApplicationWindowEvent(AccessibilityEvent event, String pkg) {
        int windowId = event.getWindowId();
        if (windowId >= 0) {
            List<AccessibilityWindowInfo> windows = null;
            try {
                windows = getWindows();
            } catch (Exception ignored) {
                // 退回包名判断
            }
            if (windows != null) {
                for (AccessibilityWindowInfo window : windows) {
                    if (window == null) {
                        continue;
                    }
                    if (window.getId() == windowId) {
                        return window.getType() == AccessibilityWindowInfo.TYPE_APPLICATION;
                    }
                }
            }
        }
        // 系统不支持窗口类型时，至少排除系统栏和输入法
        if ("com.android.systemui".equals(pkg) || "android".equals(pkg)) {
            return false;
        }
        String ime = currentInputMethodPackage();
        return ime.isEmpty() || !ime.equals(pkg);
    }

    private String currentInputMethodPackage() {
        try {
            String ime = Settings.Secure.getString(getContentResolver(),
                    Settings.Secure.DEFAULT_INPUT_METHOD);
            if (ime != null) {
                int slash = ime.indexOf('/');
                return slash > 0 ? ime.substring(0, slash) : ime;
            }
        } catch (Exception ignored) {
            // 取不到时不影响其它判断
        }
        return "";
    }

    @Override
    public void onInterrupt() {
        // 不需要处理
    }

    // ---------------------------------------------------------------- 扫描

    private void scheduleScan(final boolean fromShake) {
        if (!fromShake && !autoSkip) {
            return;
        }
        if (fromShake && scanPending) {
            // 手动摇动时取消上一轮待执行的重试
            scanToken++;
            scanPending = false;
            if (diagRecord != null) {
                diagRecord.append("result=superseded\n");
                saveDiag();
            }
        }
        if (scanPending) {
            return;
        }
        scanPending = true;
        final int token = ++scanToken;
        if (fromShake && diagExportEnabled) {
            startDiag();
        } else {
            diagRecord = null;
            diagClickInfo = null;
        }
        final int lastIndex = SCAN_DELAYS.length - 1;
        for (int i = 0; i <= lastIndex; i++) {
            final int index = i;
            handler.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (token != scanToken) {
                        return;
                    }
                    if (!fromShake && !autoSkip) {
                        scanPending = false;
                        return;
                    }
                    if (fromShake && diagRecord != null) {
                        appendDiagSnapshot("t+" + SCAN_DELAYS[index] + "ms");
                        persistDiag();
                    }
                    if (tryClickSkip(fromShake)) {
                        if (!fromShake) {
                            autoClickCount++;
                        }
                        if (fromShake && diagRecord != null) {
                            diagRecord.append("result=clicked\n");
                            if (diagClickInfo != null) {
                                diagRecord.append(diagClickInfo);
                            }
                            saveDiag();
                        }
                        scanToken++;
                        scanPending = false;
                        diagClickInfo = null;
                        vibrate();
                        return;
                    }
                    if (index == lastIndex) {
                        scanPending = false;
                        if (fromShake && diagRecord != null) {
                            diagRecord.append("result=no_click\n");
                            saveDiag();
                        }
                        diagClickInfo = null;
                    }
                }
            }, SCAN_DELAYS[i]);
        }
    }

    private boolean tryClickSkip(boolean fromShake) {
        final Rect screen = getScreenRect();
        final long totalDeadline = SystemClock.uptimeMillis() + SCAN_TOTAL_TIME_BUDGET_MS;

        List<AccessibilityWindowInfo> windows = null;
        try {
            windows = getWindows();
        } catch (Exception ignored) {
            // 窗口列表不可用时仍尝试活动窗口
        }
        if (windows != null) {
            // 输入法打开（密码/验证码/搜索框）时不点任何东西
            if (hasInputMethodWindow(windows)) {
                return false;
            }
            if (foregroundPaymentContext) {
                return false;
            }
            String activeTitle = activeWindowTitle(windows);
            if (SkipMatcher.isPaymentContext(foregroundPackage, foregroundActivity, activeTitle)) {
                foregroundPaymentContext = true;
                return false;
            }
        } else if (foregroundPaymentContext
                || SkipMatcher.isPaymentContext(foregroundPackage, foregroundActivity, "")) {
            if (!foregroundPaymentContext) {
                foregroundPaymentContext = true;
            }
            return false;
        }

        AccessibilityNodeInfo active = null;
        try {
            active = getRootInActiveWindow();
        } catch (Exception ignored) {
            // 拿不到当前窗口时继续尝试其它窗口
        }
        if (active != null) {
            long deadline = Math.min(totalDeadline,
                    SystemClock.uptimeMillis() + SCAN_TIME_BUDGET_MS);
            String title = windows == null ? "" : activeWindowTitle(windows);
            if (scanRoot(active, screen, fromShake, deadline, title)) {
                return true;
            }
        }

        // 有些广告按钮在独立窗口/悬浮窗里，getRootInActiveWindow 看不到
        if (windows == null) {
            return tryClickCoolApkSplashCoordinate(screen);
        }
        for (AccessibilityWindowInfo window : windows) {
            if (window == null) {
                continue;
            }
            int windowType = window.getType();
            // 不扫输入法、无障碍悬浮窗（如桌面宠物）、放大镜和分屏分隔条
            if (windowType == AccessibilityWindowInfo.TYPE_INPUT_METHOD
                    || windowType == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY
                    || windowType == AccessibilityWindowInfo.TYPE_MAGNIFICATION_OVERLAY
                    || windowType == AccessibilityWindowInfo.TYPE_SPLIT_SCREEN_DIVIDER) {
                continue;
            }
            if (SystemClock.uptimeMillis() >= totalDeadline) {
                break;
            }
            AccessibilityNodeInfo root = null;
            try {
                root = window.getRoot();
            } catch (Exception ignored) {
                // 窗口已消失
            }
            if (root == null) {
                continue;
            }
            if (active != null && active.equals(root)) {
                continue;
            }
            CharSequence titleCs = window.getTitle();
            String title = titleCs == null ? "" : titleCs.toString();
            long deadline = Math.min(totalDeadline,
                    SystemClock.uptimeMillis() + SCAN_TIME_BUDGET_MS);
            if (scanRoot(root, screen, fromShake, deadline, title)) {
                return true;
            }
        }
        return tryClickCoolApkSplashCoordinate(screen);
    }

    /**
     * 酷安开屏页的兜底：部分版本中 SplashAdActivity 的窗口对无障碍返回空树
     * （root=null），控件匹配完全看不到「跳过」。在确认前台就是酷安开屏 Activity
     * 且仍在启动时间窗内时，按截图量出的位置点一次右上角「跳过」。
     *
     * 只在普通匹配全部失败后调用；支付、输入法保护在进入 tryClickSkip 时已经检查。
     */
    private boolean tryClickCoolApkSplashCoordinate(Rect screen) {
        if (foregroundPaymentContext
                || !COOLAPK_PACKAGE.equals(foregroundPackage)
                || !COOLAPK_SPLASH_ACTIVITY.equals(foregroundActivity)
                || !isWithinSplashWindow(COOLAPK_PACKAGE)) {
            return false;
        }
        int x = screen.left + Math.round(screen.width() * COOLAPK_SKIP_X_RATIO);
        int y = screen.top + Math.round(screen.height() * COOLAPK_SKIP_Y_RATIO);
        x = Math.max(screen.left, Math.min(screen.right - 1, x));
        y = Math.max(screen.top, Math.min(screen.bottom - 1, y));
        Path path = new Path();
        path.moveTo(x, y);
        GestureDescription.StrokeDescription stroke =
                new GestureDescription.StrokeDescription(path, 0, 50);
        GestureDescription gesture = new GestureDescription.Builder()
                .addStroke(stroke)
                .build();
        try {
            boolean dispatched = dispatchGesture(gesture, null, null);
            if (dispatched) {
                recordDiagBlindTap(x, y, "coolapk_splash_coordinate");
            }
            return dispatched;
        } catch (Exception e) {
            return false;
        }
    }

    private boolean scanRoot(AccessibilityNodeInfo root, Rect screen, boolean fromShake,
                             long deadline, String windowTitle) {
        if (root == null || isIgnoredPackage(root)) {
            return false;
        }
        CharSequence pkgCs = root.getPackageName();
        String pkg = pkgCs == null ? "" : pkgCs.toString();
        String activity = pkg.equals(foregroundPackage) ? foregroundActivity : "";
        if (SkipMatcher.isPaymentContext(pkg, activity, windowTitle)) {
            if (pkg.equals(foregroundPackage)) {
                foregroundPaymentContext = true;
            }
            return false;
        }
        if (!fromShake && !isAutoSplashWindowOpen(pkg)) {
            return false;
        }
        if (tryClickAppRules(root, screen, pkg, deadline)) {
            return true;
        }
        if (quickFindInRoot(root, screen)) {
            return true;
        }
        if (tryClickCoolApkSplash(root, screen)) {
            return true;
        }
        return findAndClickInRoot(root, screen, deadline);
    }

    private boolean isAutoSplashWindowOpen(String pkg) {
        if (!isWithinSplashWindow(pkg)) {
            return false;
        }
        return autoClickCount < AUTO_MAX_CLICKS;
    }

    private boolean isWithinSplashWindow(String pkg) {
        if (foregroundPackage.isEmpty() || !foregroundPackage.equals(pkg)) {
            return false;
        }
        if (appEnteredAt <= 0L) {
            return false;
        }
        return SystemClock.uptimeMillis() - appEnteredAt <= AUTO_SPLASH_WINDOW_MS;
    }

    /**
     * 应用级规则（来自 GKD 订阅的简单 id 规则）。即使是手动摇动，也只在该应用的
     * 开屏时间窗内生效，避免规则 id 在普通页面出现时误点。
     */
    private boolean tryClickAppRules(AccessibilityNodeInfo root, Rect screen,
                                     String pkg, long deadline) {
        if (appRules == null || !appRules.hasRules() || !isWithinSplashWindow(pkg)) {
            return false;
        }
        List<SplashRuleEngine.Rule> rules = appRules.rulesFor(pkg);
        for (SplashRuleEngine.Rule rule : rules) {
            if (SystemClock.uptimeMillis() > deadline) {
                return false;
            }
            if (!SplashRuleEngine.activityAllowed(rule, foregroundActivity)) {
                continue;
            }
            AccessibilityNodeInfo match = appRules.findMatch(root, rule, deadline);
            if (match != null && clickNode(match, screen)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasInputMethodWindow(List<AccessibilityWindowInfo> windows) {
        if (windows == null) {
            return false;
        }
        for (AccessibilityWindowInfo window : windows) {
            if (window != null && window.getType() == AccessibilityWindowInfo.TYPE_INPUT_METHOD) {
                return true;
            }
        }
        return false;
    }

    private static String activeWindowTitle(List<AccessibilityWindowInfo> windows) {
        if (windows == null) {
            return "";
        }
        for (AccessibilityWindowInfo window : windows) {
            if (window != null && window.isActive()) {
                CharSequence title = window.getTitle();
                return title == null ? "" : title.toString();
            }
        }
        return "";
    }

    // ---------------------------------------------------------------- 摇动诊断

    private void startDiag() {
        diagRecord = new StringBuilder();
        diagClickInfo = null;
        diagPackage = "";
        diagTime = System.currentTimeMillis();
        String version = "";
        try {
            version = getPackageManager()
                    .getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception ignored) {
            // 版本号取不到不影响诊断
        }
        SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);
        diagRecord.append("=== ShakeSkip 摇动诊断 v").append(version).append(" ===\n");
        diagRecord.append("time=").append(fmt.format(new Date(diagTime))).append('\n');
        diagRecord.append("trigger=shake\n");
        diagRecord.append("foregroundPackage=").append(foregroundPackage).append('\n');
        diagRecord.append("foregroundActivity=").append(foregroundActivity).append('\n');
        diagRecord.append("autoSkip=").append(autoSkip).append('\n');
        diagRecord.append("foregroundPaymentContext=")
                .append(foregroundPaymentContext).append('\n');
        long appAge = appEnteredAt > 0
                ? SystemClock.uptimeMillis() - appEnteredAt : -1L;
        diagRecord.append("appAgeMs=").append(appAge).append('\n');
        diagRecord.append("sensitivity=")
                .append(Prefs.getSensitivity(prefs)).append('\n');
    }

    private void appendDiagSnapshot(String label) {
        if (diagRecord == null) {
            return;
        }
        final StringBuilder sb = diagRecord;
        final Rect screen = getScreenRect();
        final long deadline = SystemClock.uptimeMillis() + 600L;
        sb.append("\n--- ").append(label).append(" ---\n");
        sb.append("screen=").append(screen.left).append(',').append(screen.top)
                .append('-').append(screen.right).append(',').append(screen.bottom).append('\n');

        AccessibilityNodeInfo active = null;
        try {
            active = getRootInActiveWindow();
        } catch (Exception ignored) {
            // 拿不到活动窗口
        }
        if (active != null) {
            String pkg = pkgOf(active);
            sb.append("activePkg=").append(pkg).append('\n');
            if (diagPackage.isEmpty()) {
                diagPackage = pkg;
            }
        } else {
            sb.append("activePkg=<null>\n");
        }

        List<AccessibilityWindowInfo> windows = null;
        try {
            windows = getWindows();
        } catch (Exception ignored) {
            // 没有窗口列表
        }
        if (windows == null || windows.isEmpty()) {
            sb.append("windows=unavailable\n");
            if (active != null) {
                dumpDiagNodes(active, sb, screen, deadline);
            }
            return;
        }
        sb.append("windows=").append(windows.size()).append('\n');
        int index = 0;
        for (AccessibilityWindowInfo window : windows) {
            if (window == null) {
                continue;
            }
            if (SystemClock.uptimeMillis() > deadline) {
                sb.append("// time budget reached\n");
                break;
            }
            Rect wb = new Rect();
            try {
                window.getBoundsInScreen(wb);
            } catch (Exception ignored) {
                // 窗口失效
            }
            sb.append("win#").append(index)
                    .append(" type=").append(window.getType())
                    .append(" layer=").append(window.getLayer())
                    .append(" active=").append(window.isActive() ? 1 : 0)
                    .append(" title=\"").append(clean(window.getTitle(), 30)).append('"')
                    .append(" bounds=[").append(wb.left).append(',').append(wb.top)
                    .append(',').append(wb.right).append(',').append(wb.bottom).append("]\n");
            AccessibilityNodeInfo root = null;
            try {
                root = window.getRoot();
            } catch (Exception ignored) {
                // 窗口已消失
            }
            if (root == null) {
                sb.append("  root=null\n");
            } else {
                sb.append("  pkg=").append(pkgOf(root)).append('\n');
                dumpDiagNodes(root, sb, screen, deadline);
            }
            index++;
            if (index >= 8) {
                sb.append("// more windows omitted\n");
                break;
            }
        }
    }

    private void dumpDiagNodes(AccessibilityNodeInfo root, StringBuilder sb, Rect screen,
                               long deadline) {
        final ArrayDeque<AccessibilityNodeInfo> queue = new ArrayDeque<>();
        queue.add(root);
        final int maxVisited = 2500;
        final int maxPrinted = 500;
        int visited = 0;
        int printed = 0;
        int depth = 0;
        boolean truncated = false;
        while (!queue.isEmpty() && !truncated && depth <= 80) {
            int levelSize = queue.size();
            for (int i = 0; i < levelSize; i++) {
                AccessibilityNodeInfo node = queue.poll();
                if (node == null) {
                    continue;
                }
                visited++;
                if (visited > maxVisited || printed >= maxPrinted
                        || SystemClock.uptimeMillis() > deadline) {
                    truncated = true;
                    break;
                }
                String cls = "";
                String id = "";
                String text = "";
                String desc = "";
                boolean clickable = false;
                boolean visible = false;
                boolean enabled = false;
                Rect bounds = new Rect();
                int children = 0;
                try {
                    cls = clean(node.getClassName(), 80);
                    id = clean(node.getViewIdResourceName(), 90);
                    text = clean(node.getText(), 40);
                    desc = clean(node.getContentDescription(), 40);
                    clickable = node.isClickable();
                    visible = node.isVisibleToUser();
                    enabled = node.isEnabled();
                    node.getBoundsInScreen(bounds);
                    children = node.getChildCount();
                } catch (Exception ignored) {
                    // 节点失效，用已取到的字段输出
                }
                boolean inTopRight = bounds.width() > 0 && bounds.height() > 0
                        && bounds.right >= screen.left + screen.width() * 0.55f
                        && bounds.top <= screen.top + screen.height() * 0.35f;
                boolean specialClass = cls.contains("WebView") || cls.contains("SurfaceView")
                        || cls.contains("TextureView");
                if (!text.isEmpty() || !desc.isEmpty() || !id.isEmpty() || clickable
                        || inTopRight || specialClass) {
                    sb.append("  d").append(depth).append(' ').append(cls)
                            .append(" id=").append(id)
                            .append(" text=\"").append(text).append('"')
                            .append(" desc=\"").append(desc).append('"')
                            .append(" click=").append(clickable ? 1 : 0)
                            .append(" en=").append(enabled ? 1 : 0)
                            .append(" vis=").append(visible ? 1 : 0)
                            .append(" child=").append(children)
                            .append(" b=[").append(bounds.left).append(',').append(bounds.top)
                            .append(',').append(bounds.right).append(',').append(bounds.bottom)
                            .append("]\n");
                    printed++;
                }
                for (int c = 0; c < children; c++) {
                    AccessibilityNodeInfo child = null;
                    try {
                        child = node.getChild(c);
                    } catch (Exception ignored) {
                        // 节点失效
                    }
                    if (child != null) {
                        queue.add(child);
                    }
                }
            }
            depth++;
        }
        sb.append("  // visited=").append(visited).append(" printed=").append(printed)
                .append(truncated ? " TRUNCATED" : "").append('\n');
    }

    private void persistDiag() {
        if (diagRecord == null) {
            return;
        }
        String dump = diagRecord.toString();
        if (dump.length() > MAX_DIAG_CHARS) {
            dump = dump.substring(0, MAX_DIAG_CHARS) + "\n...(truncated)\n";
        }
        DiagExporter.export(this, dump);
    }

    private void saveDiag() {
        if (diagRecord == null) {
            return;
        }
        diagRecord.append("\n=== end ===\n");
        String dump = diagRecord.toString();
        if (dump.length() > MAX_DIAG_CHARS) {
            int half = MAX_DIAG_CHARS / 2;
            dump = dump.substring(0, half) + "\n...(truncated)...\n"
                    + dump.substring(dump.length() - half);
        }
        DiagExporter.export(this, dump);
        diagRecord = null;
    }

    private static String pkgOf(AccessibilityNodeInfo node) {
        if (node == null) {
            return "";
        }
        CharSequence pkg = node.getPackageName();
        return pkg == null ? "" : pkg.toString();
    }

    private static String clean(CharSequence value, int max) {
        if (value == null) {
            return "";
        }
        String s = value.toString().replace('\n', ' ').replace('\r', ' ').replace('"', '\'');
        if (s.length() > max) {
            s = s.substring(0, max) + "…";
        }
        return s;
    }

    private boolean isIgnoredPackage(AccessibilityNodeInfo node) {
        CharSequence pkg = node.getPackageName();
        return pkg != null && ignoredPackages.contains(pkg.toString());
    }

    private Rect getScreenRect() {
        Rect rect = new Rect();
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                WindowManager wm = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
                if (wm != null) {
                    rect.set(wm.getCurrentWindowMetrics().getBounds());
                    if (rect.width() > 0 && rect.height() > 0) {
                        return rect;
                    }
                }
            } catch (Exception ignored) {
                // 退回 DisplayMetrics
            }
        }
        DisplayMetrics dm = getResources().getDisplayMetrics();
        rect.set(0, 0, dm.widthPixels, dm.heightPixels);
        return rect;
    }

    /**
     * 广度优先扫描一个窗口：广告"跳过"按钮通常在较浅层，BFS 比 DFS 更快遇到它。
     * 找到"跳过"就点；找不到时，记住第一个位于右上角的"关闭"候选，扫描结束后点它。
     */
    private boolean findAndClickInRoot(AccessibilityNodeInfo root, Rect screen, long deadline) {
        final ArrayDeque<AccessibilityNodeInfo> queue = new ArrayDeque<>();
        queue.add(root);
        int visited = 0;
        int depth = 0;
        boolean timeUp = false;
        AccessibilityNodeInfo closeCandidate = null;

        while (!queue.isEmpty() && !timeUp && depth <= MAX_DEPTH) {
            int levelSize = queue.size();
            for (int i = 0; i < levelSize; i++) {
                AccessibilityNodeInfo node = queue.poll();
                if (node == null) {
                    continue;
                }
                visited++;
                if (visited > MAX_NODES || SystemClock.uptimeMillis() > deadline) {
                    timeUp = true;
                    break;
                }
                try {
                    if (node.isVisibleToUser()) {
                        if (isSkipNode(node)) {
                            if (clickNode(node, screen)) {
                                return true;
                            }
                        } else if (closeCandidate == null && clickClose
                                && isCloseNode(node, screen)) {
                            closeCandidate = node;
                        }
                    }
                } catch (Exception ignored) {
                    // 节点失效，继续扫描
                }

                int count;
                try {
                    count = node.getChildCount();
                } catch (Exception e) {
                    continue;
                }
                for (int c = 0; c < count; c++) {
                    AccessibilityNodeInfo child = null;
                    try {
                        child = node.getChild(c);
                    } catch (Exception ignored) {
                        // 节点失效，跳过
                    }
                    if (child != null) {
                        queue.add(child);
                    }
                }
            }
            depth++;
        }
        return closeCandidate != null && clickNode(closeCandidate, screen);
    }

    /**
     * 先让系统在整棵控件树里直接找「跳过」文字和穿山甲跳过按钮 id。
     * 这不受我们自己的 BFS 节点上限影响，广告控件藏得再深也能找到。
     */
    private boolean quickFindInRoot(AccessibilityNodeInfo root, Rect screen) {
        // findAccessibilityNodeInfosByText 本身不区分大小写，skip 同时覆盖 Skip
        String[] texts = {"跳过", "跳過", "skip"};
        for (String query : texts) {
            List<AccessibilityNodeInfo> nodes = null;
            try {
                nodes = root.findAccessibilityNodeInfosByText(query);
            } catch (Exception ignored) {
                // 某些系统实现不支持，继续走 BFS
            }
            if (nodes == null) {
                continue;
            }
            for (AccessibilityNodeInfo node : nodes) {
                if (node == null) {
                    continue;
                }
                try {
                    if (node.isVisibleToUser() && isSkipNode(node) && clickNode(node, screen)) {
                        return true;
                    }
                } catch (Exception ignored) {
                    // 节点失效
                }
            }
        }
        String[] ids = {
                "com.byted.pangle:id/tt_splash_skip_btn",
                "com.MobileTicket:id/tv_skip"
        };
        for (String id : ids) {
            List<AccessibilityNodeInfo> nodes = null;
            try {
                nodes = root.findAccessibilityNodeInfosByViewId(id);
            } catch (Exception ignored) {
                // 不支持时继续走 BFS
            }
            if (nodes == null) {
                continue;
            }
            for (AccessibilityNodeInfo node : nodes) {
                if (node == null) {
                    continue;
                }
                try {
                    if (node.isVisibleToUser() && clickNode(node, screen)) {
                        return true;
                    }
                } catch (Exception ignored) {
                    // 节点失效
                }
            }
        }
        return false;
    }

    /**
     * 酷安开屏广告有一种跳过按钮没有文字、id 也不含 skip，只能按结构定位。
     * 规则参考 GKD 订阅 com.coolapk.market「开屏广告」的第 3 条：
     * @View[clickable=true] <(2,3) FrameLayout <2 FrameLayout
     *   <<n FrameLayout[id="com.coolapk.market:id/ad_container"]
     * 即目标 View 是某 FrameLayout 的第 2/3 个子节点，该 FrameLayout 又是
     * 另一 FrameLayout 的第 2 个子节点，后者位于 ad_container 内部。
     */
    private boolean tryClickCoolApkSplash(AccessibilityNodeInfo root, Rect screen) {
        CharSequence pkg = root.getPackageName();
        if (pkg == null || !"com.coolapk.market".contentEquals(pkg)) {
            return false;
        }
        // 与 GKD 一致：搜索页、动态详情页不启用这条结构规则
        if ("com.coolapk.market".equals(foregroundPackage)
                && (foregroundActivity.startsWith("com.coolapk.market.view.search.")
                || foregroundActivity.startsWith("com.coolapk.market.view.feed."))) {
            return false;
        }
        List<AccessibilityNodeInfo> containers = null;
        try {
            containers = root.findAccessibilityNodeInfosByViewId(
                    "com.coolapk.market:id/ad_container");
        } catch (Exception ignored) {
            // 系统不支持按 id 查询时放弃这条规则
        }
        if (containers == null || containers.isEmpty()) {
            return false;
        }
        for (AccessibilityNodeInfo container : containers) {
            if (container == null) {
                continue;
            }
            ArrayDeque<AccessibilityNodeInfo> queue = new ArrayDeque<>();
            queue.add(container);
            int visited = 0;
            while (!queue.isEmpty() && visited < 1500) {
                AccessibilityNodeInfo node = queue.poll();
                if (node == null) {
                    continue;
                }
                visited++;
                try {
                    if (node.isVisibleToUser() && isCoolApkSkipView(node)
                            && clickNode(node, screen)) {
                        return true;
                    }
                    int count = node.getChildCount();
                    for (int i = 0; i < count; i++) {
                        AccessibilityNodeInfo child = null;
                        try {
                            child = node.getChild(i);
                        } catch (Exception ignored) {
                            // 节点失效
                        }
                        if (child != null) {
                            queue.add(child);
                        }
                    }
                } catch (Exception ignored) {
                    // 节点失效
                }
            }
        }
        return false;
    }

    private boolean isCoolApkSkipView(AccessibilityNodeInfo node) {
        try {
            if (!isClassNamed(node, "View") || !node.isClickable()) {
                return false;
            }
            AccessibilityNodeInfo parent = node.getParent();
            if (parent == null || !isClassNamed(parent, "FrameLayout")) {
                return false;
            }
            int nodeIndex = childIndexOf(parent, node);
            if (nodeIndex != 1 && nodeIndex != 2) {
                return false;
            }
            AccessibilityNodeInfo grandParent = parent.getParent();
            if (grandParent == null || !isClassNamed(grandParent, "FrameLayout")) {
                return false;
            }
            if (childIndexOf(grandParent, parent) != 1) {
                return false;
            }
            // 不同版本里 <<n 的层级可能略有差异：第二个 FrameLayout 本身
            // 也可能是 ad_container，这里一并接受。
            if (isCoolApkAdContainer(grandParent)) {
                return true;
            }
            AccessibilityNodeInfo ancestor = grandParent.getParent();
            for (int i = 0; i < 30 && ancestor != null; i++) {
                if (isCoolApkAdContainer(ancestor)) {
                    return true;
                }
                ancestor = ancestor.getParent();
            }
        } catch (Exception ignored) {
            // 节点失效
        }
        return false;
    }

    /** 等价于 GKD 类选择器：name='View' 或 name 以 '.View' 结尾。 */
    private static boolean isClassNamed(AccessibilityNodeInfo node, String simpleName) {
        CharSequence cls = node.getClassName();
        if (cls == null) {
            return false;
        }
        String name = cls.toString();
        return name.equals(simpleName) || name.endsWith("." + simpleName);
    }

    private static boolean isCoolApkAdContainer(AccessibilityNodeInfo node) {
        if (!isClassNamed(node, "FrameLayout")) {
            return false;
        }
        String id = null;
        try {
            id = node.getViewIdResourceName();
        } catch (Exception ignored) {
            // 节点失效
        }
        return "com.coolapk.market:id/ad_container".equals(id);
    }

    private static int childIndexOf(AccessibilityNodeInfo parent, AccessibilityNodeInfo child) {
        try {
            int count = parent.getChildCount();
            for (int i = 0; i < count; i++) {
                AccessibilityNodeInfo item = null;
                try {
                    item = parent.getChild(i);
                } catch (Exception ignored) {
                    // 节点失效
                }
                if (sameNode(item, child)) {
                    return i;
                }
            }
        } catch (Exception ignored) {
            // 节点失效
        }
        return -1;
    }

    private static boolean sameNode(AccessibilityNodeInfo a, AccessibilityNodeInfo b) {
        if (a == null || b == null) {
            return false;
        }
        try {
            if (a.equals(b)) {
                return true;
            }
        } catch (Exception ignored) {
            // 继续用属性和坐标比较
        }
        try {
            String idA = a.getViewIdResourceName();
            String idB = b.getViewIdResourceName();
            if (idA != null && !idA.equals(idB)) {
                return false;
            }
            CharSequence classA = a.getClassName();
            CharSequence classB = b.getClassName();
            if (classA == null || classB == null
                    || !classA.toString().equals(classB.toString())) {
                return false;
            }
            Rect boundsA = new Rect();
            Rect boundsB = new Rect();
            a.getBoundsInScreen(boundsA);
            b.getBoundsInScreen(boundsB);
            return boundsA.equals(boundsB);
        } catch (Exception ignored) {
            return false;
        }
    }

    private boolean isSkipNode(AccessibilityNodeInfo node) {
        CharSequence text = node.getText();
        CharSequence desc = node.getContentDescription();
        String textStr = text == null ? "" : text.toString();
        String descStr = desc == null ? "" : desc.toString();
        // 文件列表/聊天附件里的文件名（ShakeSkip-*.apk、*.md 等）不是跳过按钮
        if (SkipMatcher.isFileName(textStr) || SkipMatcher.isFileName(descStr)) {
            return false;
        }
        if (SkipMatcher.isSkip(textStr)) {
            return true;
        }
        if (SkipMatcher.isSkip(descStr)) {
            return true;
        }
        // contentDescription 只认明确的广告 SDK 控件名/资源 id，
        // 不能把任意含 "skip" 的文字（如 ShakeSkip）当控件 id。
        if (SkipMatcher.isSkipDesc(descStr)) {
            return true;
        }
        String viewId = null;
        try {
            viewId = node.getViewIdResourceName();
        } catch (Exception ignored) {
            // 没有 id 权限或节点失效
        }
        return SkipMatcher.isSkipId(viewId);
    }

    private boolean isCloseNode(AccessibilityNodeInfo node, Rect screen) {
        CharSequence text = node.getText();
        CharSequence desc = node.getContentDescription();
        String textStr = text == null ? "" : text.toString();
        String descStr = desc == null ? "" : desc.toString();
        boolean explicitAdClose = SkipMatcher.isAdClose(textStr)
                || SkipMatcher.isAdClose(descStr);
        boolean matched = SkipMatcher.isClose(textStr)
                || SkipMatcher.isClose(descStr);
        if (!matched) {
            String viewId = null;
            try {
                viewId = node.getViewIdResourceName();
            } catch (Exception ignored) {
                // 没有 id 权限或节点失效
            }
            matched = SkipMatcher.isCloseId(viewId);
        }
        if (!matched) {
            return false;
        }
        // 关闭兜底只用于开屏时间窗内，并且必须有广告上下文或明确的“关闭广告”文案；
        // 文件分享、聊天等普通界面的右上角 X 不点。
        if (!isWithinSplashWindow(pkgOf(node))) {
            return false;
        }
        if (!explicitAdClose && !hasAdContext(node)
                && !SkipMatcher.isAdContext(foregroundActivity)) {
            return false;
        }
        // 只把位于屏幕右上区域的"关闭 / ×"当作广告关闭按钮
        Rect bounds = new Rect();
        node.getBoundsInScreen(bounds);
        if (bounds.width() <= 0 || bounds.height() <= 0) {
            return false;
        }
        float rightLine = screen.left + screen.width() * 0.60f;
        float topLine = screen.top + screen.height() * 0.32f;
        return bounds.right >= rightLine && bounds.top <= topLine;
    }

    private boolean hasAdContext(AccessibilityNodeInfo node) {
        AccessibilityNodeInfo current = node;
        for (int i = 0; i < 12 && current != null; i++) {
            try {
                if (SkipMatcher.isAdContext(current.getViewIdResourceName())) {
                    return true;
                }
                CharSequence cls = current.getClassName();
                if (cls != null && SkipMatcher.isAdContext(cls.toString())) {
                    return true;
                }
                current = current.getParent();
            } catch (Exception ignored) {
                return false;
            }
        }
        return false;
    }

    private boolean clickNode(AccessibilityNodeInfo node, Rect screen) {
        long screenArea = (long) screen.width() * screen.height();
        AccessibilityNodeInfo current = node;
        for (int i = 0; i < 5 && current != null; i++) {
            try {
                if (current.isClickable() && current.isEnabled() && current.isVisibleToUser()) {
                    boolean safe = (i == 0);
                    if (!safe) {
                        Rect r = new Rect();
                        current.getBoundsInScreen(r);
                        long area = (long) r.width() * r.height();
                        // 不点击占据大半屏幕的"可点击父容器"，避免把整张广告点开
                        safe = area > 0 && area < screenArea * 40 / 100;
                    }
                    if (safe && current.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                        recordDiagClick(current, "action_click");
                        return true;
                    }
                }
                current = current.getParent();
            } catch (Exception e) {
                break;
            }
        }

        // 兜底：有些广告的跳过控件不暴露点击动作，直接点它的中心
        Rect bounds = new Rect();
        node.getBoundsInScreen(bounds);
        long area = (long) bounds.width() * bounds.height();
        if (area <= 0 || area >= screenArea * 40 / 100) {
            return false;
        }
        int x = Math.max(screen.left, Math.min(screen.right - 1, bounds.centerX()));
        int y = Math.max(screen.top, Math.min(screen.bottom - 1, bounds.centerY()));
        Path path = new Path();
        path.moveTo(x, y);
        GestureDescription.StrokeDescription stroke =
                new GestureDescription.StrokeDescription(path, 0, 50);
        GestureDescription gesture = new GestureDescription.Builder()
                .addStroke(stroke)
                .build();
        try {
            boolean dispatched = dispatchGesture(gesture, null, null);
            if (dispatched) {
                recordDiagClick(node, "gesture_tap");
            }
            return dispatched;
        } catch (Exception e) {
            return false;
        }
    }

    private void recordDiagClick(AccessibilityNodeInfo target, String via) {
        if (diagRecord == null || target == null) {
            return;
        }
        try {
            Rect bounds = new Rect();
            target.getBoundsInScreen(bounds);
            String id = "";
            try {
                id = clean(target.getViewIdResourceName(), 90);
            } catch (Exception ignored) {
                // 节点失效
            }
            if (diagPackage.isEmpty()) {
                diagPackage = pkgOf(target);
            }
            diagClickInfo = "  clicked via=" + via
                    + " pkg=" + pkgOf(target)
                    + " cls=" + clean(target.getClassName(), 80)
                    + " id=" + id
                    + " text=\"" + clean(target.getText(), 40) + "\""
                    + " desc=\"" + clean(target.getContentDescription(), 40) + "\""
                    + " clickable=" + (target.isClickable() ? 1 : 0)
                    + " b=[" + bounds.left + "," + bounds.top + ","
                    + bounds.right + "," + bounds.bottom + "]\n";
        } catch (Exception ignored) {
            // 诊断记录失败不影响点击
        }
    }

    private void recordDiagBlindTap(int x, int y, String reason) {
        if (diagRecord == null) {
            return;
        }
        diagClickInfo = "  clicked via=blind_tap reason=" + reason
                + " x=" + x + " y=" + y + "\n";
    }

    private void vibrate() {
        if (!vibrateOnSkip) {
            return;
        }
        try {
            Vibrator vibrator = null;
            if (Build.VERSION.SDK_INT >= 31) {
                VibratorManager manager =
                        (VibratorManager) getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
                if (manager != null) {
                    vibrator = manager.getDefaultVibrator();
                }
            } else {
                vibrator = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
            }
            if (vibrator == null || !vibrator.hasVibrator()) {
                return;
            }
            if (Build.VERSION.SDK_INT >= 26) {
                vibrator.vibrate(VibrationEffect.createOneShot(
                        35, VibrationEffect.DEFAULT_AMPLITUDE));
            } else {
                vibrator.vibrate(35);
            }
        } catch (Exception ignored) {
            // 震动失败不影响跳过
        }
    }
}
