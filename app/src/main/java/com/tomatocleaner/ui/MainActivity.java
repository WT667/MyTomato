package com.tomatocleaner.ui;

import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.tomatocleaner.BuildConfig;
import com.tomatocleaner.R;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;

/**
 * 首页：模块状态、陪伴文案（可点击切换）、三个番茄系应用（固定启用）、版本与构建时间。
 *
 * 功能开关已取消，模块整体由 LSPosed 启用/停用控制。
 */
public class MainActivity extends AppCompatActivity {

    private static final String REPO_URL = "https://github.com/WT667/MyTomato";
    private static final String RELEASES_URL = REPO_URL + "/releases";
    private static final String UI_PREFS = "ui";
    private static final String KEY_QUOTE_INDEX = "quote_index";
    /** quotes 数组中「你陪着我的时候，我从没有羡慕过任何人」的位置 */
    private static final int DEFAULT_QUOTE_INDEX = 26;

    private int quoteIndex;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        ((TextView) findViewById(R.id.tv_build_time)).setText(BuildConfig.BUILD_TIME);

        bindQuote();
        refreshState();
        checkBridge();
        findViewById(R.id.btn_check_update).setOnClickListener(v -> openReleases());
        findViewById(R.id.btn_author).setOnClickListener(v -> openUrl(REPO_URL));
    }


    // ---------------- 陪伴文案 -------------------------

    private void bindQuote() {
        final String[] quotes = getResources().getStringArray(R.array.quotes);
        final TextView tv = findViewById(R.id.tv_quote);
        if (quotes.length == 0) {
            return;
        }
        quoteIndex = getSharedPreferences(UI_PREFS, MODE_PRIVATE)
                .getInt(KEY_QUOTE_INDEX, DEFAULT_QUOTE_INDEX);
        if (quoteIndex < 0 || quoteIndex >= quotes.length) {
            quoteIndex = 0;
        }
        renderQuote(tv, quotes[quoteIndex]);

        tv.setOnClickListener(v -> {
            String[] all = getResources().getStringArray(R.array.quotes);
            if (all.length == 0) {
                return;
            }
            quoteIndex = (quoteIndex + 1) % all.length;
            getSharedPreferences(UI_PREFS, MODE_PRIVATE)
                    .edit().putInt(KEY_QUOTE_INDEX, quoteIndex).apply();
            v.animate().scaleX(0.97f).scaleY(0.97f).setDuration(90)
                    .withEndAction(() -> v.animate().scaleX(1f).scaleY(1f)
                            .setDuration(130).start())
                    .start();
            renderQuote((TextView) v, all[quoteIndex]);
        });
    }

    private void renderQuote(TextView tv, String text) {
        tv.setText(text);
        // 长句自动降字号，避免卡片高度大幅跳动
        tv.setTextSize(text.length() > 20 ? 15f : 17f);
    }

    // ---------------- 注入状态 -------------------------

    private void refreshState() {
        TextView title = findViewById(R.id.tv_state_title);
        TextView sub = findViewById(R.id.tv_state_sub);
        TextView icon = findViewById(R.id.tv_state_icon);

        String last = readLastRecord();
        if (last == null) {
            title.setText("尚未检测到注入");
            sub.setVisibility(View.VISIBLE);
            sub.setText("在 LSPosed 启用本模块后，重新打开一次目标 App");
            icon.setText("!");
            icon.setTextColor(getColor(R.color.bg));
            icon.setBackgroundTintList(
                    android.content.res.ColorStateList.valueOf(getColor(R.color.warn_text)));
            return;
        }

        title.setText("模块已启用");
        sub.setVisibility(View.VISIBLE);
        sub.setText(describeRecord(last));
        icon.setText("✓");
        icon.setTextColor(getColor(R.color.bg));
        icon.setBackgroundTintList(
                android.content.res.ColorStateList.valueOf(getColor(R.color.green)));
    }

    /** 把 active.log 的一行（pkg|时间戳|版本）转成「番茄畅听 6.8.0.32 · 12-01 10:11 完成注入」。 */
    private String describeRecord(String record) {
        if (record == null) {
            return "";
        }
        String[] parts = record.split("\\|");
        String pkg = parts.length > 0 ? parts[0] : record;
        String ver = parts.length > 2 ? parts[2] : "";
        long ts = 0L;
        if (parts.length > 1) {
            try {
                ts = Long.parseLong(parts[1]);
            } catch (Throwable ignored) {
            }
        }
        String time = new java.text.SimpleDateFormat("MM-dd HH:mm",
                java.util.Locale.getDefault())
                .format(new java.util.Date(ts > 0 ? ts : System.currentTimeMillis()));
        StringBuilder sb = new StringBuilder(targetName(pkg));
        if (!ver.isEmpty()) {
            sb.append(' ').append(ver);
        }
        sb.append(" · ").append(time).append(" 完成注入");
        return sb.toString();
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

    // ---------------- 自检 / 更新入口 -------------------------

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

    private void openReleases() {
        openUrl(RELEASES_URL);
    }

    private void openUrl(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Throwable t) {
            Toast.makeText(this, "没有可用的浏览器，请手动访问 " + url,
                    Toast.LENGTH_LONG).show();
        }
    }
}
