package com.tomatocleaner.ui;

import android.app.ActivityManager;
import android.app.AlertDialog;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.StatFs;
import android.text.format.Formatter;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.tomatocleaner.R;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 首页：模块状态、设备信息、三个番茄系应用（固定启用）、版本信息。
 *
 * 功能开关已取消，模块整体由 LSPosed 启用/停用控制。
 */
public class MainActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        ((android.widget.TextView) findViewById(R.id.tv_version))
                .setText("当前版本 v" + myVersion());

        refreshState();
        checkBridge();
        findViewById(R.id.btn_check_update).setOnClickListener(v -> checkUpdate());
    }

    private String myVersion() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Throwable t) {
            return "1.3.5";
        }
    }

    // ---------------- 设备信息 -------------------------

    // ---------------- 注入状态 -------------------------

    private void refreshState() {
        TextView title = findViewById(R.id.tv_state_title);
        TextView sub = findViewById(R.id.tv_state_sub);
        TextView icon = findViewById(R.id.tv_state_icon);

        String last = readLastRecord();
        if (last == null) {
            title.setText("尚未检测到注入");
            sub.setVisibility(android.view.View.VISIBLE);
            sub.setText("在 LSPosed 启用本模块后，重新打开一次目标 App");
            icon.setText("!");
            icon.setTextColor(getColor(R.color.bg));
            icon.setBackgroundTintList(
                    android.content.res.ColorStateList.valueOf(getColor(R.color.warn_text)));
            return;
        }

        String[] parts = last.split("\\|");
        String name = targetName(parts.length > 0 ? parts[0] : "");
        long time = 0L;
        if (parts.length > 1) {
            try {
                time = Long.parseLong(parts[1]);
            } catch (Throwable ignored) {
                time = 0L;
            }
        }
        String clock = new SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())
                .format(new Date(time == 0L ? System.currentTimeMillis() : time));
        boolean fresh = time > 0 && System.currentTimeMillis() - time < 10 * 60 * 1000L;

        title.setText("模块已启用");
        sub.setVisibility(android.view.View.GONE);
        icon.setText("✓");
        icon.setTextColor(getColor(R.color.bg));
        icon.setBackgroundTintList(
                android.content.res.ColorStateList.valueOf(getColor(R.color.green)));
    }

    private String readLastRecord() {
        File file = new File(getFilesDir(), "active.log");
        if (!file.exists()) {
            return null;
        }
        String last = null;
        BufferedReader reader = null;
        try {
            reader = new BufferedReader(new InputStreamReader(
                    new FileInputStream(file), "UTF-8"));
            String line;
            while ((line = reader.readLine()) != null) {
                if (!line.trim().isEmpty()) {
                    last = line;
                }
            }
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (reader != null) {
                try {
                    reader.close();
                } catch (Throwable ignored) {
                }
            }
        }
        return last;
    }

    private String targetName(String pkg) {
        switch (pkg) {
            case "com.xs.fm":
                return "番茄畅听";
            case "com.dragon.read":
                return "番茄免费小说";
            case "com.phoenix.read":
                return "红果免费短剧";
            default:
                return pkg;
        }
    }

    // ---------------- 自检 / 检查更新 -------------------------

    private void checkBridge() {
        Cursor cursor = null;
        try {
            cursor = getContentResolver().query(
                    Uri.parse("content://com.tomatocleaner.config/flag?key=module"),
                    null, null, null, null);
            if (cursor == null || !cursor.moveToFirst()) {
                Toast.makeText(this, "配置通道未就绪，请覆盖安装后重试", Toast.LENGTH_LONG).show();
            }
        } catch (Throwable t) {
            Toast.makeText(this, "配置通道异常：" + t.getClass().getSimpleName(),
                    Toast.LENGTH_LONG).show();
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
    }

    private void checkUpdate() {
        Toast.makeText(this, "正在检查更新…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            String tag = null;
            try {
                java.net.HttpURLConnection conn = (java.net.HttpURLConnection)
                        new java.net.URL("https://api.github.com/repos/WT667/MyTomato/releases/latest")
                                .openConnection();
                conn.setConnectTimeout(8000);
                conn.setReadTimeout(8000);
                conn.setRequestProperty("Accept", "application/vnd.github+json");
                conn.setRequestProperty("User-Agent", "MyTomato");
                if (conn.getResponseCode() == 200) {
                    StringBuilder sb = new StringBuilder();
                    BufferedReader reader = new BufferedReader(
                            new InputStreamReader(conn.getInputStream(), "UTF-8"));
                    String line;
                    while ((line = reader.readLine()) != null) {
                        sb.append(line);
                    }
                    reader.close();
                    tag = new org.json.JSONObject(sb.toString()).optString("tag_name", "");
                }
                conn.disconnect();
            } catch (Throwable ignored) {
                tag = null;
            }
            final String remote = tag;
            runOnUiThread(() -> {
                if (remote == null || remote.isEmpty()) {
                    Toast.makeText(this, "检查失败，请确认网络可用", Toast.LENGTH_SHORT).show();
                } else if (isNewer(remote, myVersion())) {
                    Toast.makeText(this, "发现新版本 " + remote, Toast.LENGTH_LONG).show();
                } else {
                    Toast.makeText(this, "已是最新版本 v" + myVersion(), Toast.LENGTH_SHORT).show();
                }
            });
        }).start();
    }

    private boolean isNewer(String remote, String local) {
        String r = remote.replace("v", "").replace("V", "").trim();
        String[] a = r.split("\\.");
        String[] b = local.split("\\.");
        int len = Math.max(a.length, b.length);
        for (int i = 0; i < len; i++) {
            int x = 0;
            int y = 0;
            try {
                x = i < a.length ? Integer.parseInt(a[i].replaceAll("[^0-9]", "")) : 0;
                y = i < b.length ? Integer.parseInt(b[i]) : 0;
            } catch (Throwable ignored) {
                return false;
            }
            if (x != y) {
                return x > y;
            }
        }
        return false;
    }
}
