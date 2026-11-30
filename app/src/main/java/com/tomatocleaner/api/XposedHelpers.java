package com.tomatocleaner.api;

import java.lang.reflect.Method;

/**
 * 反射版 XposedHelpers：只实现本模块实际用到的部分。
 */
public final class XposedHelpers {

    private XposedHelpers() {
    }

    /** 找不到就返回 null，且不写日志（老 Xposed API 的语义）。 */
    public static Class<?> findClassIfExists(String className, ClassLoader classLoader) {
        try {
            return Class.forName(className, false, classLoader);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 老 API 的 callMethod：按名字 + 参数个数反射调用，失败返回 null。 */
    public static Object callMethod(Object obj, String methodName, Object... args) {
        if (obj == null || methodName == null) {
            return null;
        }
        int count = args == null ? 0 : args.length;
        Class<?> clazz = obj instanceof Class ? (Class<?>) obj : obj.getClass();
        while (clazz != null) {
            for (Method m : clazz.getDeclaredMethods()) {
                if (!m.getName().equals(methodName) || m.getParameterCount() != count) {
                    continue;
                }
                try {
                    m.setAccessible(true);
                    return m.invoke(obj instanceof Class ? null : obj, args);
                } catch (Throwable ignored) {
                }
            }
            clazz = clazz.getSuperclass();
        }
        return null;
    }

    /** 带参数类型列表的 callMethod。 */
    public static Object callMethod(Object obj, String methodName, Class<?>[] parameterTypes,
                                    Object... args) {
        if (obj == null || methodName == null) {
            return null;
        }
        Class<?> clazz = obj instanceof Class ? (Class<?>) obj : obj.getClass();
        while (clazz != null) {
            try {
                Method m = clazz.getDeclaredMethod(methodName, parameterTypes);
                m.setAccessible(true);
                return m.invoke(obj instanceof Class ? null : obj, args);
            } catch (Throwable ignored) {
            }
            clazz = clazz.getSuperclass();
        }
        return null;
    }

    public static Class<?> findClass(String className, ClassLoader classLoader) {
        try {
            return Class.forName(className, false, classLoader);
        } catch (Throwable t) {
            XposedBridge.log("找不到类 " + className);
            return null;
        }
    }

    public static void findAndHookMethod(String className, ClassLoader classLoader,
                                         String methodName, Object... typesAndCallback) {
        Class<?> clazz = findClass(className, classLoader);
        if (clazz != null) {
            findAndHookMethod(clazz, methodName, typesAndCallback);
        }
    }

    public static void findAndHookMethod(Class<?> clazz, String methodName,
                                         Object... typesAndCallback) {
        if (clazz == null || typesAndCallback == null) {
            return;
        }
        int count = typesAndCallback.length;
        XC_MethodHook callback = null;
        if (count > 0 && typesAndCallback[count - 1] instanceof XC_MethodHook) {
            callback = (XC_MethodHook) typesAndCallback[count - 1];
            count--;
        }
        if (callback == null) {
            XposedBridge.log("缺少回调：" + clazz.getName() + "#" + methodName);
            return;
        }

        Class<?>[] parameterTypes = new Class<?>[count];
        for (int i = 0; i < count; i++) {
            Object type = typesAndCallback[i];
            if (type instanceof Class<?>) {
                parameterTypes[i] = (Class<?>) type;
            } else if (type instanceof String) {
                parameterTypes[i] = findClass((String) type, clazz.getClassLoader());
            } else {
                parameterTypes[i] = null;
            }
        }

        Method target = null;
        try {
            target = clazz.getDeclaredMethod(methodName, parameterTypes);
        } catch (Throwable ignored) {
            target = null;
        }
        if (target == null) {
            for (Method candidate : clazz.getDeclaredMethods()) {
                if (candidate.getName().equals(methodName)
                        && candidate.getParameterCount() == count) {
                    target = candidate;
                    break;
                }
            }
        }
        if (target == null) {
            XposedBridge.log("找不到方法 " + clazz.getName() + "#" + methodName);
            return;
        }
        XposedBridge.install(target, callback);
    }

    public static Object getObjectField(Object obj, String fieldName) {
        try {
            java.lang.reflect.Field field = obj.getClass().getDeclaredField(fieldName);
            field.setAccessible(true);
            return field.get(obj);
        } catch (Throwable t) {
            return null;
        }
    }

    public static void setObjectField(Object obj, String fieldName, Object value) {
        try {
            java.lang.reflect.Field field = obj.getClass().getDeclaredField(fieldName);
            field.setAccessible(true);
            field.set(obj, value);
        } catch (Throwable ignored) {
        }
    }
}
