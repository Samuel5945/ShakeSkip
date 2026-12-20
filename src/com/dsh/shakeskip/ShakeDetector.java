package com.dsh.shakeskip;

import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.os.SystemClock;

/**
 * 用加速度传感器检测"摇一摇"。
 *
 * 先做低通滤波估算重力，取线性加速度的模长；一次合格摇动需要在 1 秒内出现
 * 两次超过阈值的上升沿，避免走路、轻碰手机造成误触发。
 */
class ShakeDetector implements SensorEventListener {

    interface Listener {
        void onShake(float magnitude);
    }

    private static final float ALPHA = 0.8f;
    private static final long EDGE_WINDOW_MS = 1000L;
    private static final long COOLDOWN_MS = 900L;

    private final Listener listener;
    private final float[] gravity = new float[3];
    private boolean hasGravity;
    private boolean wasAbove;
    private int edges;
    private long lastEdgeTime;
    private long lastShakeTime;
    private float threshold = 13.0f;
    private float magnitude;

    ShakeDetector(Listener listener) {
        this.listener = listener;
    }

    void setThreshold(float threshold) {
        this.threshold = threshold;
    }

    float getThreshold() {
        return threshold;
    }

    /** 最近一次采样算出的线性加速度（m/s²），用于界面上的摇动测试。 */
    float getMagnitude() {
        return magnitude;
    }

    void reset() {
        hasGravity = false;
        wasAbove = false;
        edges = 0;
        magnitude = 0f;
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (event.sensor.getType() != Sensor.TYPE_ACCELEROMETER) {
            return;
        }
        float x = event.values[0];
        float y = event.values[1];
        float z = event.values[2];

        if (!hasGravity) {
            gravity[0] = x;
            gravity[1] = y;
            gravity[2] = z;
            hasGravity = true;
            return;
        }

        gravity[0] = ALPHA * gravity[0] + (1f - ALPHA) * x;
        gravity[1] = ALPHA * gravity[1] + (1f - ALPHA) * y;
        gravity[2] = ALPHA * gravity[2] + (1f - ALPHA) * z;

        float lx = x - gravity[0];
        float ly = y - gravity[1];
        float lz = z - gravity[2];
        magnitude = (float) Math.sqrt(lx * lx + ly * ly + lz * lz);

        long now = SystemClock.elapsedRealtime();
        boolean above = magnitude > threshold;
        if (above && !wasAbove) {
            if (now - lastEdgeTime > EDGE_WINDOW_MS) {
                edges = 0;
            }
            edges++;
            lastEdgeTime = now;
            if (edges >= 2 && now - lastShakeTime > COOLDOWN_MS) {
                edges = 0;
                lastShakeTime = now;
                listener.onShake(magnitude);
            }
        }
        wasAbove = above;
        if (!above && now - lastEdgeTime > EDGE_WINDOW_MS) {
            edges = 0;
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
        // 不需要处理
    }
}
