package com.dsh.shakeskip;

import android.content.Context;
import android.content.SharedPreferences;

/** 应用内设置（Activity 与无障碍服务共用同一份 SharedPreferences）。 */
final class Prefs {
    static final String NAME = "shakeskip";
    static final String KEY_SENSITIVITY = "sensitivity";
    static final String KEY_VIBRATE = "vibrate";
    static final String KEY_CLOSE = "close";
    static final String KEY_AUTO = "auto";
    static final String KEY_LAST_UPDATE_CHECK = "last_update_check";

    /** 线性加速度峰值阈值（m/s²）：低 / 中 / 高三种灵敏度。 */
    static final float[] THRESHOLDS = {18.0f, 13.0f, 9.5f};

    private Prefs() { }

    static SharedPreferences get(Context context) {
        return context.getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    static int getSensitivity(SharedPreferences prefs) {
        int value = prefs.getInt(KEY_SENSITIVITY, 1);
        return value < 0 ? 0 : (value > 2 ? 2 : value);
    }

    static String sensitivityLabel(int value) {
        return value == 0 ? "低" : (value == 2 ? "高" : "中");
    }
}
