package com.tomatocleaner.hook;

import android.app.AndroidAppHelper;
import android.app.Application;
import android.net.Uri;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * 模块入口：按包名分发。
 *
 * 挂载时机改为 Application.onCreate 之后，原因有两个：
 *  1. 此时 AndroidAppHelper.currentApplication() 才可用，才能走 ConfigProvider 读开关；
 *  2. 宿主业务还没开始跑，挂 hook 依然来得及。
 */
public class XposedEntry implements IXposedHookLoadPackage {

    private static final String TAG = "TomatoCleaner";
    private static final String[] TARGETS = {
            "com.xs.fm", "com.dragon.read", "com.phoenix.read"
    };

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) throws Throwable {
        if (!isTarget(lpparam.packageName)) return;

        XposedHelpers.findAndHookMethod(Application.class, "onCreate",
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        try {
                            dispatch(lpparam);
                        } catch (Throwable t) {
                            XposedBridge.log(TAG + ": 初始化失败 " + t);
                        }
                    }
                });
        XposedBridge.log(TAG + ": 已等待 Application 创建 -> " + lpparam.packageName);
    }

    private boolean isTarget(String pkg) {
        for (String target : TARGETS) {
            if (target.equals(pkg)) return true;
        }
        return false;
    }

    private void dispatch(XC_LoadPackage.LoadPackageParam lpparam) {
        switch (lpparam.packageName) {
            case "com.xs.fm":
                XposedBridge.log(TAG + ": 注入番茄畅听");
                new FanqieListenHook(lpparam).start();
                break;

            case "com.dragon.read":
                XposedBridge.log(TAG + ": 注入番茄免费小说");
                new FanqieNovelHook(lpparam).start();
                break;

            case "com.phoenix.read":
                XposedBridge.log(TAG + ": 注入红果短剧");
                new HongguoHook(lpparam).start();
                new PlayerUiHook(lpparam).start();
                new PlaybackDefaultsHook(lpparam.classLoader).start();
                break;

            default:
                break;
        }
        reportActive(lpparam.packageName);
    }

    /** 注入完成后向模块上报，让模块 App 能显示「已生效」 */
    private void reportActive(String pkg) {
        try {
            Application app = AndroidAppHelper.currentApplication();
            if (app == null) return;
            app.getContentResolver().call(
                    Uri.parse("content://com.tomatocleaner.config"), "report", pkg, null);
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": 状态上报失败 " + t);
        }
    }
}
