package com.tomatocleaner.hook;

import android.app.AndroidAppHelper;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;

import java.util.HashMap;
import java.util.Map;

import de.robv.android.xposed.XposedBridge;

/**
 * Hook 侧的开关读取器。
 *
 * 走 ConfigProvider（content://com.tomatocleaner.config/flag?key=xxx），
 * 每个键只查一次并缓存；读不到时默认 true，避免模块因为配置通道异常而整体失效。
 */
public final class ModuleConfig {

    private static final String AUTHORITY = "com.tomatocleaner.config";
    private static final Map<String, Boolean> CACHE = new HashMap<>();

    private ModuleConfig() {
    }

    public static boolean isEnabled(String key) {
        synchronized (CACHE) {
            Boolean cached = CACHE.get(key);
            if (cached != null) return cached;
        }
        boolean value = query(key);
        synchronized (CACHE) {
            CACHE.put(key, value);
        }
        XposedBridge.log("TomatoCleaner: 开关 " + key + " = " + value);
        return value;
    }

    /** 配置变更后清缓存（预留） */
    public static void invalidate() {
        synchronized (CACHE) {
            CACHE.clear();
        }
    }

    private static boolean query(String key) {
        Context context = null;
        try {
            context = AndroidAppHelper.currentApplication();
        } catch (Throwable ignored) {
            // 取不到上下文时走默认值
        }
        if (context == null) return true;

        Cursor cursor = null;
        try {
            cursor = context.getContentResolver().query(
                    Uri.parse("content://" + AUTHORITY + "/flag?key=" + key),
                    null, null, null, null);
            if (cursor != null && cursor.moveToFirst()) {
                return cursor.getInt(0) == 1;
            }
        } catch (Throwable t) {
            XposedBridge.log("TomatoCleaner: 读取开关失败 " + key + " -> " + t);
        } finally {
            if (cursor != null) {
                try { cursor.close(); } catch (Throwable ignored) { }
            }
        }
        return true;
    }
}
