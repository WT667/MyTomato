package com.tomatocleaner.hook;

import android.app.Application;
import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import com.tomatocleaner.api.XC_LoadPackage;
import com.tomatocleaner.api.XC_MethodHook;
import com.tomatocleaner.api.XposedBridge;
import com.tomatocleaner.api.XposedHelpers;

import com.tomatocleaner.hook.listen.ListenPurify;
import com.tomatocleaner.hook.novel.NovelSuite;

import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam;

/**
 * 模块入口（libxposed API 102）。
 *
 * onPackageReady 时宿主 ClassLoader 已就绪，直接在这里挂 Hook，
 * 比等 Application.onCreate 更早。Application 创建后再做两件事：
 *  1. 往模块 App 回写注入记录（首页显示用）；
 *  2. 在目标 App 里弹一次提示，作为「真的注入进来了」的直观证据。
 */
public class XposedEntry extends XposedModule {

    private static final String[] TARGETS = {
            "com.xs.fm", "com.dragon.read", "com.phoenix.read"
    };

    @Override
    public void onPackageReady(PackageReadyParam param) {
        String pkg = param.getPackageName();
        if (!isTarget(pkg)) {
            return;
        }

        XposedBridge.attach(this);
        XposedBridge.log("进入作用域进程 " + pkg);

        XC_LoadPackage.LoadPackageParam lpparam =
                new XC_LoadPackage.LoadPackageParam(pkg, param.getClassLoader());
        try {
            dispatch(lpparam);
            XposedBridge.log("注入完成 " + pkg);
        } catch (Throwable t) {
            XposedBridge.log("注入失败 " + pkg, t);
        }

        hookApplicationCreate(pkg);
    }

    private boolean isTarget(String pkg) {
        for (String target : TARGETS) {
            if (target.equals(pkg)) {
                return true;
            }
        }
        return false;
    }

    private void dispatch(XC_LoadPackage.LoadPackageParam lpparam) {
        switch (lpparam.packageName) {
            case "com.xs.fm":
                // 番茄畅听改用 fanqie-enhance v1.9.52（40+ 处 hook，含语音广告/金币浮层/时长伪装）
                new ListenPurify().install(lpparam.classLoader);
                break;
            case "com.dragon.read":
                // 番茄小说改用 FQ-Module 净化套件（首页/书架/底栏/广告/弹窗/开屏全覆盖）
                NovelSuite.install(lpparam.classLoader);
                break;
            case "com.phoenix.read":
                new HongguoHook(lpparam).start();
                new PlayerUiHook(lpparam).start();
                new PlaybackDefaultsHook(lpparam.classLoader).start();
                break;
            default:
                break;
        }
    }

    private void hookApplicationCreate(final String pkg) {
        XposedHelpers.findAndHookMethod(Application.class, "onCreate", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                Object app = param.thisObject;
                if (!(app instanceof Context)) {
                    return;
                }
                final Context ctx = (Context) app;
                reportActive(ctx, pkg);
                toastOnce(ctx, pkg);
            }
        });
    }

    /**
     * 只在主进程提示，且每个包只提示一次（按版本号区分），
     * 避免番茄畅听的 :player / :push 等子进程反复重启时一直弹。
     */
    private void toastOnce(final Context ctx, final String pkg) {
        if (!pkg.equals(processName())) {
            return;
        }
        final String flagKey = "toast_" + pkg;
        try {
            android.content.SharedPreferences sp =
                    ctx.getSharedPreferences("tomato_cleaner_toast", Context.MODE_PRIVATE);
            if (sp.getBoolean(flagKey, false)) {
                return;
            }
            sp.edit().putBoolean(flagKey, true).apply();
        } catch (Throwable ignored) {
        }
        new Handler(Looper.getMainLooper()).post(() -> {
            try {
                Toast.makeText(ctx, "MyTomato 已生效 · " + shortName(pkg),
                        Toast.LENGTH_SHORT).show();
            } catch (Throwable ignored) {
            }
        });
    }


    private String processName() {
        try {
            if (android.os.Build.VERSION.SDK_INT >= 28) {
                return Application.getProcessName();
            }
        } catch (Throwable ignored) {
        }
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            java.lang.reflect.Method m = at.getDeclaredMethod("getProcessName");
            m.setAccessible(true);
            Object v = m.invoke(null);
            if (v instanceof String) {
                return (String) v;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private void reportActive(Context ctx, String pkg) {
        try {
            android.os.Bundle extras = new android.os.Bundle();
            extras.putString("ver", hostVersion(ctx, pkg));
            ctx.getContentResolver().call(
                    Uri.parse("content://com.tomatocleaner.config"), "report", pkg, extras);
            XposedBridge.log("状态已回写 " + pkg + " " + extras.getString("ver"));
        } catch (Throwable t) {
            XposedBridge.log("状态回写失败 " + pkg + " -> " + t);
        }
    }

    /** 宿主 App 自己的版本号（注入后就是目标进程，读它自己最准）。 */
    private String hostVersion(Context ctx, String pkg) {
        try {
            android.content.pm.PackageInfo pi = ctx.getPackageManager().getPackageInfo(pkg, 0);
            String name = pi.versionName == null ? "" : pi.versionName;
            return name + " (" + pi.versionCode + ")";
        } catch (Throwable t) {
            return "";
        }
    }

    private String shortName(String pkg) {
        switch (pkg) {
            case "com.xs.fm":
                return "番茄畅听";
            case "com.dragon.read":
                return "番茄免费小说";
            case "com.phoenix.read":
                return "红果短剧";
            default:
                return pkg;
        }
    }
}
