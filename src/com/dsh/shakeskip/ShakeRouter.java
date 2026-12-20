package com.dsh.shakeskip;

import android.os.SystemClock;

/**
 * 前台服务和（兜底的）无障碍服务都可能检测到同一次摇动，这里统一去重，
 * 并通知无障碍服务开始扫描。
 */
final class ShakeRouter {
    private static final long DEDUPE_MS = 800L;
    private static long lastDispatch;

    private ShakeRouter() { }

    static void onShake(float magnitude) {
        long now = SystemClock.elapsedRealtime();
        synchronized (ShakeRouter.class) {
            if (now - lastDispatch < DEDUPE_MS) {
                return;
            }
            lastDispatch = now;
        }
        ShakeAccessibilityService service = ShakeAccessibilityService.getInstance();
        if (service != null) {
            service.onShakeDetected(magnitude);
        }
    }
}
