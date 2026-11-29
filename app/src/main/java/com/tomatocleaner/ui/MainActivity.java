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

        bindDeviceInfo();
        refreshState();
        checkBridge();

        findViewById(R.id.btn_state_detail).setOnClickListener(v -> showStateDetail());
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

    private void bindDeviceInfo() {
        ((TextView) findViewById(R.id.tv_model)).setText(Build.MODEL);
        ((TextView) findViewById(R.id.tv_android))
                .setText(Build.VERSION.RELEASE + " · API " + Build.VERSION.SDK_INT);
        ((TextView) findViewById(R.id.tv_arch))
                .setText(Build.SUPPORTED_ABIS.length > 0 ? Build.SUPPORTED_ABIS[0] : "未知");

        String ram = "—";
        try {
            ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            if (am != null) {
                am.getMemoryInfo(mi);
                ram = Formatter.formatFileSize(this, mi.totalMem);
            }
        } catch (Throwable ignored) {
            ram = "不可读取";
        }
        ((TextView) findViewById(R.id.tv_ram)).setText(ram);

        try {
            StatFs fs = new StatFs(getFilesDir().getAbsolutePath());
            long total = fs.getTotalBytes();
            long free = fs.getAvailableBytes();
            long used = total - free;
            int percent = total > 0 ? (int) (used * 100L / total) : 0;
            ((TextView) findViewById(R.id.tv_storage)).setText(
                    Formatter.formatFileSize(this, used) + " / "
                            + Formatter.formatFileSize(this, total) + " · " + percent + "%");
            ((ProgressBar) findViewById(R.id.pb_storage)).setProgress(percent);
        } catch (Throwable t) {
            ((TextView) findViewById(R.id.tv_storage)).setText("不可读取");
        }
    }

    // ---------------- 注入状态 -------------------------

    private void refreshState() {
        TextView title = findViewById(R.id.tv_state_title);
        TextView sub = findViewById(R.id.tv_state_sub);
        TextView icon = findViewById(R.id.tv_state_icon);

        String last = readLastRecord();
        if (last == null) {
            title.setText("尚未检测到注入");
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

        title.setText(fresh ? "模块已启用" : "模块已启用（目标 App 未在运行）");
        sub.setText(fresh
                ? name + " · " + clock + " 完成注入"
                : "上次注入 " + name + " · " + clock);
        icon.setText("✓");
        icon.setTextColor(getColor(R.color.bg));
        icon.setBackgroundTintList(
                android.content.res.ColorStateList.valueOf(getColor(R.color.green)));
    }

    private void showStateDetail() {
        if (readLastRecord() == null) {
            new AlertDialog.Builder(this)
                    .setTitle("模块状态")
                    .setMessage("未读取到注入记录。\n\n"
                            + "检查顺序：\n"
                            + "1. LSPosed 中已启用本模块\n"
                            + "2. 模块为 API 102 现代模块，作用域已静态声明为三个番茄系 App\n"
                            + "3. 强制停止目标 App 后重新打开\n"
                            + "4. 目标 App 版本与 Hook 适配一致")
                    .setPositiveButton("知道了", null)
                    .show();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("最近的注入记录")
                .setMessage(recordsText())
                .setPositiveButton("关闭", null)
                .show();
    }

    private String recordsText() {
        File file = new File(getFilesDir(), "active.log");
        if (!file.exists()) {
            return "暂无记录";
        }
        List<String> lines = new ArrayList<>();
        BufferedReader reader = null;
        try {
            reader = new BufferedReader(new InputStreamReader(
                    new FileInputStream(file), "UTF-8"));
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.trim().isEmpty()) {
                    continue;
                }
                String[] p = line.split("\\|");
                long t = 0L;
                if (p.length > 1) {
                    try {
                        t = Long.parseLong(p[1]);
                    } catch (Throwable ignored) {
                        t = 0L;
                    }
                }
                String clock = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault())
                        .format(new Date(t == 0L ? System.currentTimeMillis() : t));
                lines.add(clock + "   " + targetName(p.length > 0 ? p[0] : ""));
            }
        } catch (Throwable ignored) {
            return "记录读取失败";
        } finally {
            if (reader != null) {
                try {
                    reader.close();
                } catch (Throwable ignored) {
                }
            }
        }
        if (lines.isEmpty()) {
            return "暂无记录";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = lines.size() - 1; i >= 0 && i >= lines.size() - 8; i--) {
            sb.append(lines.get(i)).append('\n');
        }
        return sb.toString().trim();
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
