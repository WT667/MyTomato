package com.tomatocleaner.hook;

import android.app.Application;
import android.content.Context;
import android.net.Uri;

import com.tomatocleaner.api.XC_LoadPackage;
import com.tomatocleaner.api.XC_MethodHook;
import com.tomatocleaner.api.XposedBridge;
import com.tomatocleaner.api.XposedHelpers;

import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam;

/**
 * 模块入口（libxposed API 102）。
 *
 * 现代模块由框架在作用域进程内实例化，onPackageReady 时宿主 ClassLoader 已就绪，
 * 直接在这里挂 Hook，比等 Application.onCreate 更早。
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
                new FanqieListenHook(lpparam).start();
                break;
            case "com.dragon.read":
                new FanqieNovelHook(lpparam).start();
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

    /** Application 创建后把注入结果回写给模块 App，用于首页状态显示 */
    private void hookApplicationCreate(final String pkg) {
        XposedHelpers.findAndHookMethod(Application.class, "onCreate", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                Object app = param.thisObject;
                if (app instanceof Context) {
                    try {
                        ((Context) app).getContentResolver().call(
                                Uri.parse("content://com.tomatocleaner.config"), "report", pkg, null);
                    } catch (Throwable t) {
                        XposedBridge.log("状态上报失败 " + t);
                    }
                }
            }
        });
    }
}
