package com.tomatocleaner.hook;

/**
 * 功能开关：按最新需求改为「全部固定开启」，由 LSPosed 模块总开关统一控制。
 * 保留该类是为了不改变各 Hook 的调用点。
 */
public final class ModuleConfig {

    private ModuleConfig() {
    }

    public static boolean isEnabled(String key) {
        return true;
    }

    public static void invalidate() {
    }
}
