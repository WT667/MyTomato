package com.tomatocleaner.hook.novel;

import com.tomatocleaner.api.XposedBridge;

/**
 * 番茄小说净化套件入口（移植自 FQ-Module v1.6.59 / 番茄 7.4.7.32 实测）。
 *
 * 五个功能各自 try：某个功能在这版对不上，只它自己哑，不影响其它。
 */
public final class NovelSuite {

    public static final String HOST = "com.dragon.read";
    public static final String VERSION = "fq-1.6.59";

    private NovelSuite() {
    }

    public static void install(ClassLoader cl) {
        XposedBridge.log("===== 番茄净化 v" + VERSION + " =====");
        try {
            AdBlock.install(cl);
        } catch (Throwable t) {
            Log.e("广告拦截安装失败", t);
        }
        try {
            PopupGate.install(cl);
        } catch (Throwable t) {
            Log.e("弹窗拦截安装失败", t);
        }
        try {
            Sweeper.install(cl);
        } catch (Throwable t) {
            Log.e("界面净化安装失败", t);
        }
        try {
            BottomBar.install(cl);
        } catch (Throwable t) {
            Log.e("底栏安装失败", t);
        }
        try {
            Entrances.install(cl);
        } catch (Throwable t) {
            Log.e("入口删除安装失败", t);
        }
        Host.summary("总");
    }
}
