package com.tomatocleaner.hook;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;

/**
 * 类名兜底解析：当写死的混淆类名在新版本上消失时，按「业务包名 + 结构形状」把它找回来。
 *
 * 前提是番茄的**业务包名不混淆**（只有最后的类名会变，例如
 * `com.dragon.read.reader.speech.ad.AudioAdManager` 里的 `AudioAdManager`
 * 换成别的名字，但 `com.dragon.read.reader.speech.ad` 这个前缀一直在）。
 * 所以只要枚举 dex 里的类名、按前缀过滤，再逐个校验方法形状，就能重新认出目标。
 *
 * 开销：枚举一次全部 dex 类名是毫秒级，forEachName 校验只发生在加点名的类上，
 * 因此只在「候选名全部落空」时才调用，并且结果缓存。
 */
public final class Resolver {

    public interface Shape {
        boolean match(Class<?> c);
    }

    private static final Object LOCK = new Object();
    private static volatile List<String> sAllClasses;

    private Resolver() {
    }

    /** 枚举宿主所有 dex 里的类名（含 split）。只做一次，结果缓存。 */
    public static List<String> allClasses(ClassLoader cl) {
        List<String> cache = sAllClasses;
        if (cache != null) {
            return cache;
        }
        synchronized (LOCK) {
            if (sAllClasses != null) {
                return sAllClasses;
            }
            List<String> out = new ArrayList<>();
            try {
                Class<?> bdc = Class.forName("dalvik.system.BaseDexClassLoader");
                Field pathListF = bdc.getDeclaredField("pathList");
                pathListF.setAccessible(true);
                Object pathList = pathListF.get(cl);
                if (pathList != null) {
                    Field dexElementsF = pathList.getClass().getDeclaredField("dexElements");
                    dexElementsF.setAccessible(true);
                    Object[] elements = (Object[]) dexElementsF.get(pathList);
                    if (elements != null) {
                        for (Object element : elements) {
                            String path = (String) readField(element, "path");
                            if (path == null) {
                                continue;
                            }
                            collectDex(path, out);
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
            sAllClasses = out;
            return out;
        }
    }

    private static void collectDex(String path, List<String> out) {
        dalvik.system.DexFile dex = null;
        try {
            dex = new dalvik.system.DexFile(path);
            Enumeration<String> en = dex.entries();
            while (en.hasMoreElements()) {
                out.add(en.nextElement());
            }
        } catch (Throwable ignored) {
        } finally {
            if (dex != null) {
                try {
                    dex.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    /**
     * 在指定业务包下按结构找类。
     *
     * @param pkgPrefix 业务包前缀，如 "com.dragon.read.reader.speech.ad"（末尾不用带点）
     */
    public static Class<?> findInPackage(ClassLoader cl, String pkgPrefix, Shape shape) {
        List<String> names = allClasses(cl);
        if (names.isEmpty()) {
            return null;
        }
        for (String name : names) {
            if (!name.startsWith(pkgPrefix)) {
                continue;
            }
            if (name.indexOf('$') >= 0) {
                continue; // 内部类先不看，命中率低且开销大
            }
            try {
                Class<?> c = Class.forName(name, false, cl);
                if (shape.match(c)) {
                    return c;
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    /** 类里是否有一个同名、参数个数为 n 的方法。 */
    public static boolean hasMethod(Class<?> c, String method, int paramCount) {
        if (c == null || method == null) {
            return false;
        }
        for (java.lang.reflect.Method m : c.getDeclaredMethods()) {
            if (m.getName().equals(method) && m.getParameterCount() == paramCount) {
                return true;
            }
        }
        return false;
    }

    private static Object readField(Object target, String name) {
        try {
            Field f = target.getClass().getDeclaredField(name);
            f.setAccessible(true);
            return f.get(target);
        } catch (Throwable t) {
            return null;
        }
    }
}
