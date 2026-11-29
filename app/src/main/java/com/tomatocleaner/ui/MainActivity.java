package com.tomatocleaner.ui;

import android.app.ActivityManager;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.StatFs;
import android.text.format.Formatter;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.materialswitch.MaterialSwitch;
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
 * 首页：模块状态、设备信息、三个番茄系应用入口、版本信息。
 * 每个应用的开关在独立设置页里，写入 SharedPreferences，
 * Hook 进程通过 ConfigProvider 读取。
 */
public class MainActivity extends AppCompatActivity {

    private static final String PREFS = "tomato_cleaner_prefs";
    private static final String[] KEYS_NOVEL = {"novel_tab", "novel_float"};
    private static final String[] KEYS_LISTEN = {"listen_vip", "listen_ad"};
    private static final String[] KEYS_HONGGUO = {"hongguo_tab", "hongguo_float"};

    private SharedPreferences sp;
    private final Handler toastHandler = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        sp = getSharedPreferences(PREFS, MODE_PRIVATE);

        bindDeviceInfo();
        refreshState();
        refreshSummaries();
        checkBridge();

        findViewById(R.id.btn_set_novel).setOnClickListener(
                v -> openSettings("番茄免费小说", "com.dragon.read", KEYS_NOVEL));
        findViewById(R.id.btn_set_listen).setOnClickListener(
                v -> openSettings("番茄畅听", "com.xs.fm", KEYS_LISTEN));
        findViewById(R.id.btn_set_hongguo).setOnClickListener(
                v -> openSettings("红果免费短剧", "com.phoenix.read", KEYS_HONGGUO));
        findViewById(R.id.btn_state_detail).setOnClickListener(v -> showStateDetail());
        findViewById(R.id.btn_check_update).setOnClickListener(v -> checkUpdate());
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
            sub.setText("在 LSPosed 启用本模块并勾选目标 App，再重新打开一次");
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
        String last = readLastRecord();
        if (last == null) {
            new AlertDialog.Builder(this)
                    .setTitle("模块状态")
                    .setMessage("未读取到任何注入记录。\n\n"
                            + "检查顺序：\n"
                            + "1. LSPosed 中已启用本模块\n"
                            + "2. 作用域勾选了番茄小说 / 番茄畅听 / 红果\n"
                            + "3. 强制停止目标 App 后重新打开\n"
                            + "4. 模块 App 与目标 App 处于同一用户空间")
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
        if (!file.exists()) return "暂无记录";
        List<String> lines = new ArrayList<>();
        BufferedReader reader = null;
        try {
            reader = new BufferedReader(new InputStreamReader(
                    new FileInputStream(file), "UTF-8"));
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.trim().isEmpty()) continue;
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
        if (lines.isEmpty()) return "暂无记录";
        StringBuilder sb = new StringBuilder();
        for (int i = lines.size() - 1; i >= 0 && i >= lines.size() - 8; i--) {
            sb.append(lines.get(i)).append('\n');
        }
        return sb.toString().trim();
    }

    private String readLastRecord() {
        File file = new File(getFilesDir(), "active.log");
        if (!file.exists()) return null;
        String last = null;
        BufferedReader reader = null;
        try {
            reader = new BufferedReader(new InputStreamReader(
                    new FileInputStream(file), "UTF-8"));
            String line;
            while ((line = reader.readLine()) != null) {
                if (!line.trim().isEmpty()) last = line;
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

    // ---------------- 开关 -------------------------

    private void refreshSummaries() {
        setSummary(KEYS_NOVEL, R.id.tv_novel_sum);
        setSummary(KEYS_LISTEN, R.id.tv_listen_sum);
        setSummary(KEYS_HONGGUO, R.id.tv_hongguo_sum);
    }

    private void setSummary(String[] keys, int viewId) {
        int on = 0;
        for (String key : keys) {
            if (sp.getBoolean(key, true)) on++;
        }
        TextView tv = findViewById(viewId);
        tv.setText(on + "/" + keys.length + " 项已开启");
        tv.setTextColor(getColor(on == 0 ? R.color.text_tertiary : R.color.text_secondary));
    }

    private void openSettings(String title, String pkg, String[] keys) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(4), dp(20), 0);

        for (String key : keys) {
            MaterialSwitch sw = new MaterialSwitch(this);
            sw.setText(labelOf(key));
            sw.setTextSize(15);
            sw.setTextColor(getColor(R.color.text_primary));
            sw.setChecked(sp.getBoolean(key, true));
            sw.setOnCheckedChangeListener((b, v) -> save(key, v));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(12);
            box.addView(sw, lp);

            TextView desc = new TextView(this);
            desc.setText(descOf(key));
            desc.setTextSize(12);
            desc.setTextColor(getColor(R.color.text_tertiary));
            desc.setPadding(dp(2), dp(2), 0, 0);
            box.addView(desc);
        }

        new AlertDialog.Builder(this)
                .setTitle(title + "  ·  " + pkg)
                .setView(box)
                .setPositiveButton("完成", null)
                .setNegativeButton("全部开启", (d, w) -> {
                    for (String key : keys) {
                        sp.edit().putBoolean(key, true).apply();
                    }
                    refreshSummaries();
                    hint("已全部开启 · 重启目标 App 后生效");
                })
                .show();
    }

    private void save(String key, boolean value) {
        sp.edit().putBoolean(key, value).apply();
        refreshSummaries();
        hint(value ? "已开启 · 重启目标 App 后生效" : "已关闭 · 重启目标 App 后生效");
    }

    private String labelOf(String key) {
        switch (key) {
            case "listen_vip":
                return "VIP 免听";
            case "listen_ad":
                return "去广告";
            case "novel_tab":
                return "精简底部 tab";
            case "novel_float":
                return "去悬浮球";
            case "hongguo_tab":
                return "精简底部 tab";
            case "hongguo_float":
                return "去悬浮球";
            default:
                return key;
        }
    }

    private String descOf(String key) {
        switch (key) {
            case "listen_vip":
                return "解锁会员音频，跳过付费提示";
            case "listen_ad":
                return "开屏、插屏、推广页一并拦截";
            case "novel_tab":
                return "去掉短剧 / 赚钱 / 商城入口";
            case "novel_float":
                return "金币挂件、增长条、发帖球屏蔽";
            case "hongguo_tab":
                return "底部只保留「首页 / 剧场 / 我的」";
            case "hongguo_float":
                return "金币挂件、增长条、发帖球屏蔽";
            default:
                return "";
        }
    }

    private void hint(String text) {
        toastHandler.removeCallbacksAndMessages(null);
        toastHandler.postDelayed(() -> Toast.makeText(this, text, Toast.LENGTH_SHORT).show(), 500);
    }

    // ---------------- 自检 / 检查更新 -------------------------

    private void checkBridge() {
        Cursor cursor = null;
        try {
            cursor = getContentResolver().query(
                    Uri.parse("content://com.tomatocleaner.config/flag?key=listen_vip"),
                    null, null, null, null);
            if (cursor == null || !cursor.moveToFirst()) {
                Toast.makeText(this, "配置通道未就绪，请覆盖安装后重试", Toast.LENGTH_LONG).show();
            }
        } catch (Throwable t) {
            Toast.makeText(this, "配置通道异常：" + t.getClass().getSimpleName(),
                    Toast.LENGTH_LONG).show();
        } finally {
            if (cursor != null) cursor.close();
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
                    while ((line = reader.readLine()) != null) sb.append(line);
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
                } else if (isNewer(remote, "1.3.2")) {
                    Toast.makeText(this, "发现新版本 " + remote, Toast.LENGTH_LONG).show();
                } else {
                    Toast.makeText(this, "已是最新版本 v1.3.2", Toast.LENGTH_SHORT).show();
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
            if (x != y) return x > y;
        }
        return false;
    }

    private int dp(float value) {
        return (int) (getResources().getDisplayMetrics().density * value + 0.5f);
    }
}
