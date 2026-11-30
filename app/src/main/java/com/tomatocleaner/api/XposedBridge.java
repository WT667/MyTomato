package com.tomatocleaner.api;

import android.util.Log;

import java.lang.reflect.Executable;
import java.lang.reflect.Member;
import java.lang.reflect.Method;
import java.util.Arrays;

import io.github.libxposed.api.XposedInterface;

/**
 * libxposed API 102 适配层：对上提供旧的 XposedBridge 语义，对下调用新 API。
 */
public final class XposedBridge {

    public static final String LOG_TAG = "TomatoCleaner";

    private static volatile XposedInterface sFramework;

    private XposedBridge() {
    }

    public static void attach(XposedInterface framework) {
        sFramework = framework;
    }

    public static XposedInterface framework() {
        return sFramework;
    }

    public static void log(Throwable t) {
        XposedInterface f = sFramework;
        if (f != null) {
            f.log(Log.ERROR, LOG_TAG, "异常", t);
        }
    }

    public static void log(String msg) {
        XposedInterface f = sFramework;
        if (f != null) {
            f.log(Log.INFO, LOG_TAG, msg);
        }
        try {
            Log.d("TomatoCleaner", msg);
        } catch (Throwable ignored) {
        }
    }

    public static void log(String msg, Throwable tr) {
        XposedInterface f = sFramework;
        if (f != null) {
            f.log(Log.ERROR, LOG_TAG, msg, tr);
        }
    }

    public static void hookAllMethods(Class<?> clazz, String methodName, XC_MethodHook callback) {
        if (clazz == null) {
            return;
        }
        for (Method method : clazz.getDeclaredMethods()) {
            if (method.getName().equals(methodName)) {
                install(method, callback);
            }
        }
    }

    public static void hookAllMethods(String className, ClassLoader classLoader,
                                       String methodName, XC_MethodHook callback) {
        hookAllMethods(XposedHelpers.findClass(className, classLoader), methodName, callback);
    }

    public static void hookAllConstructors(Class<?> clazz, XC_MethodHook callback) {
        if (clazz == null) {
            return;
        }
        for (java.lang.reflect.Constructor<?> c : clazz.getDeclaredConstructors()) {
            installExecutable(c, callback);
        }
    }

    public static void hookAllConstructors(String className, ClassLoader classLoader,
                                           XC_MethodHook callback) {
        hookAllConstructors(XposedHelpers.findClass(className, classLoader), callback);
    }

    /** 老 API 的 hookMethod：对单个方法挂钩。 */
    public static void hookMethod(Member member, XC_MethodHook callback) {
        if (member instanceof Method) {
            install((Method) member, callback);
        }
    }

    static void install(final Method method, final XC_MethodHook callback) {
        installExecutable(method, callback);
    }

    /** 构造方法也能挂：libxposed 的 hook 接受 Executable。 */
    static void installExecutable(final Executable method, final XC_MethodHook callback) {
        final XposedInterface f = sFramework;
        if (f == null) {
            return;
        }
        try {
            method.setAccessible(true);
            f.hook(method)
                    .setPriority(XposedInterface.PRIORITY_DEFAULT)
                    .intercept(chain -> {
                        XC_MethodHook.MethodHookParam param = new XC_MethodHook.MethodHookParam();
                        param.method = method;
                        param.thisObject = chain.getThisObject();
                        param.args = chain.getArgs().toArray();
                        Object[] original = param.args;

                        try {
                            callback.beforeHookedMethod(param);
                        } catch (Throwable t) {
                            log("before 异常 " + method, t);
                        }
                        if (param.hasResult) {
                            return param.result;
                        }

                        Object result;
                        if (param.args != original || !Arrays.equals(param.args, original)) {
                            result = chain.proceed(param.args);
                        } else {
                            result = chain.proceed();
                        }

                        param.result = result;
                        param.hasResult = true;
                        try {
                            callback.afterHookedMethod(param);
                        } catch (Throwable t) {
                            log("after 异常 " + method, t);
                        }
                        return param.result;
                    });
        } catch (Throwable t) {
            log("挂载失败 " + method.getDeclaringClass().getName() + "#" + method.getName(), t);
        }
    }
}
