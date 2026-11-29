package com.tomatocleaner.api;

/**
 * 兼容旧式 XC_LoadPackage.LoadPackageParam 的最小结构。
 */
public final class XC_LoadPackage {

    public static class LoadPackageParam {
        public final String packageName;
        public final ClassLoader classLoader;

        public LoadPackageParam(String packageName, ClassLoader classLoader) {
            this.packageName = packageName;
            this.classLoader = classLoader;
        }
    }
}
