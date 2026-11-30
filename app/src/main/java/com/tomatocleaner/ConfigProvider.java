package com.tomatocleaner;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Bundle;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.util.ArrayList;
import java.util.List;

/**
 * 配置读取通道：Hook 进程（目标 App 的进程）通过 ContentResolver 查询本模块的开关状态。
 *
 * 为什么不用 XSharedPreferences：Android 11+ 的 SELinux 禁止目标 App 读取本模块私有目录，
 * XSharedPreferences 拿到的永远是空值，这正是一堆模块「开关看起来能拨但不起作用」的原因。
 * ContentProvider 是系统允许的跨进程通道，稳定可用。
 */
public class ConfigProvider extends ContentProvider {

    public static final String AUTHORITY = "com.tomatocleaner.config";
    public static final String PREFS = "tomato_cleaner_prefs";

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
                        String[] selectionArgs, String sortOrder) {
        String key = uri.getQueryParameter("key");
        Context ctx = getContext();
        if (key == null || ctx == null) return null;

        boolean enabled = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(key, true);
        MatrixCursor cursor = new MatrixCursor(new String[]{"value"});
        cursor.addRow(new Object[]{enabled ? 1 : 0});
        return cursor;
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    /**
     * 状态上报通道：被 Hook 的目标 App 进程启动并完成注入后，调用
     *   content://com.tomatocleaner.config  method="report"  arg=<包名>
     * 这里把记录落到模块私有目录的 active.log，主界面读取后直接展示「已生效」。
     */
    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        Bundle result = new Bundle();
        if ("report".equals(method) && arg != null) {
            Context ctx = getContext();
            if (ctx != null) {
                String ver = extras == null ? null : extras.getString("ver");
                appendActive(ctx, arg, ver);
                result.putBoolean("ok", true);
            }
        }
        return result;
    }

    private static void appendActive(Context ctx, String pkg, String ver) {
        File file = new File(ctx.getFilesDir(), "active.log");
        List<String> lines = new ArrayList<>();
        try {
            if (file.exists()) {
                BufferedReader reader = new BufferedReader(
                        new InputStreamReader(new FileInputStream(file), "UTF-8"));
                String line;
                while ((line = reader.readLine()) != null) {
                    if (!line.trim().isEmpty()) lines.add(line);
                }
                reader.close();
            }
            // 同一个包名只保留最新一条，避免多进程反复启动堆出一长串相同记录
            java.util.Iterator<String> it = lines.iterator();
            while (it.hasNext()) {
                String old = it.next();
                if (old.startsWith(pkg + "|")) {
                    it.remove();
                }
            }
            String entry = pkg + "|" + System.currentTimeMillis();
            if (ver != null && !ver.trim().isEmpty()) {
                entry = entry + "|" + ver.trim();
            }
            lines.add(entry);
            while (lines.size() > 8) lines.remove(0);

            BufferedWriter writer = new BufferedWriter(
                    new OutputStreamWriter(new FileOutputStream(file), "UTF-8"));
            for (String line : lines) {
                writer.write(line);
                writer.newLine();
            }
            writer.close();
        } catch (Throwable ignored) {
            // 上报失败不影响模块本体
        }
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
