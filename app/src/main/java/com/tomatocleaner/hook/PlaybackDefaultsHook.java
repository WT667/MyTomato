package com.tomatocleaner.hook;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * 播放默认值 v2（倍速 / 画质）。
 *
 * 依据 HGModule 源码定位到的真实挂载点：
 *
 *  画质 —— 走字节公开 SDK，完全不依赖混淆：
 *    类  com.ss.ttvideoengine.TTVideoEngine
 *    点  configResolution(Resolution)
 *    列表 model.getSupportResolutions()
 *
 *  倍速 —— 宿主封装播放器的固定方法名（类名混淆但方法名不变）：
 *    setPlaySpeed(int)   百分比制，100 = 1.0x
 *    setSpeed(float)     小数制
 *
 * 与 HGModule 的差别：倍速只强制「播放器首次设置」那一次，之后用户手动调速不再被覆盖。
 */
public final class PlaybackDefaultsHook {

    private static final String TAG = "Tomato-Playback";

    /* ================= 可调配置 ================= */

    public static boolean ENABLE = true;
    /** 默认倍速；<=0 不处理 */
    public static float DEFAULT_SPEED = 0f;
    /** 默认画质上限；<=0 不处理；常用 1080 / 720 / 540 */
    public static int DEFAULT_QUALITY = 0;
    /** 只打印发现结果、不实际改动（第一次调试用） */
    public static boolean PROBE = false;

    /** 字节播放器引擎（公开 SDK，类名不混淆） */
    private static final String ENGINE_CLASS = "com.ss.ttvideoengine.TTVideoEngine";
    private static final String ENGINE_PACKAGE = "com.ss.ttvideoengine.";
    /** 宿主播放器所在的类名前缀（用于定位倍速方法） */
    private static final String[] HOST_PREFIXES = {
            "com.dragon.read", "com.phoenix"
    };
    /** 倍速方法名（源码确认） */
    private static final Set<String> SPEED_METHODS = new HashSet<>(Arrays.asList(
            "setPlaySpeed", "setSpeed", "setPlaybackSpeed", "setVideoSpeed"
    ));

    private final ClassLoader classLoader;
    private final AtomicBoolean engineHooked = new AtomicBoolean(false);
    private final Set<String> scanned = ConcurrentHashMap.newKeySet();
    private final Set<String> speedHooked = ConcurrentHashMap.newKeySet();
    /** 已强制过一次的播放器实例 */
    private final Map<Object, Boolean> speedApplied = new WeakHashMap<>();

    public PlaybackDefaultsHook(ClassLoader classLoader) {
        this.classLoader = classLoader;
    }

    public void start() {
        if (!ENABLE) return;
        if (DEFAULT_SPEED <= 0f && DEFAULT_QUALITY <= 0) {
            XposedBridge.log(TAG + ": 未配置默认值，跳过");
            return;
        }
        hookClassLoading();
        XposedBridge.log(TAG + ": 启动，速度=" + DEFAULT_SPEED + " 画质=" + DEFAULT_QUALITY + " PROBE=" + PROBE);
    }

    /* ======================= 类加载监听 ======================= */

    private void hookClassLoading() {
        XposedHelpers.findAndHookMethod(ClassLoader.class, "loadClass", String.class,
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        Object result = param.getResult();
                        if (!(result instanceof Class)) return;
                        Class<?> clazz = (Class<?>) result;
                        String name = clazz.getName();

                        if (name.equals(ENGINE_CLASS)) {
                            hookEngine(clazz);
                            return;
                        }
                        if (name.startsWith(ENGINE_PACKAGE)) return;
                        if (!isHostClass(name)) return;
                        if (!scanned.add(name)) return;
                        try {
                            scanSpeedMethods(clazz);
                        } catch (Throwable t) {
                            XposedBridge.log(TAG + ": 扫描异常 " + name + " " + t);
                        }
                    }
                });
    }

    private boolean isHostClass(String name) {
        for (String prefix : HOST_PREFIXES) {
            if (name.startsWith(prefix)) return true;
        }
        return false;
    }

    /* ======================= 画质 ======================= */

    private void hookEngine(Class<?> engineClass) {
        if (DEFAULT_QUALITY <= 0) return;
        if (!engineHooked.compareAndSet(false, true)) return;

        Method target = null;
        for (Method method : engineClass.getDeclaredMethods()) {
            if (!method.getName().equals("configResolution")) continue;
            if (method.getParameterCount() != 1) continue;
            Class<?> resType = method.getParameterTypes()[0];
            if (!resType.getName().startsWith(ENGINE_PACKAGE)) continue;
            target = method;
            break;
        }
        if (target == null) {
            XposedBridge.log(TAG + ": 未找到 configResolution(Resolution)，画质跳过");
            return;
        }

        final Class<?> resolutionType = target.getParameterTypes()[0];

        if (PROBE) {
            XposedBridge.log(TAG + ": [画质挂载点] " + ENGINE_CLASS + "#configResolution(" + resolutionType.getSimpleName() + ")");
            for (Object constant : resolutionType.isEnum() ? resolutionType.getEnumConstants() : new Object[0]) {
                XposedBridge.log(TAG + ": [画质枚举] " + constant + " -> rank " + rankOf(constant));
            }
            return;
        }

        XposedBridge.hookAllMethods(engineClass, "configResolution", new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                if (param.args.length != 1 || param.args[0] == null) return;
                Object engine = param.thisObject;
                Object requested = param.args[0];

                List<Object> supported = collectSupported(engine);
                Object picked = pick(supported, requested, resolutionType);
                if (picked != null && picked != requested) {
                    param.args[0] = picked;
                    XposedBridge.log(TAG + ": 画质 " + requested + " -> " + picked
                            + "（支持 " + supported.size() + " 档）");
                }
            }
        });
        XposedBridge.log(TAG + ": 已挂载画质 " + ENGINE_CLASS + "#configResolution");
    }

    /** 从引擎实例里找 VideoModel，调 getSupportResolutions() */
    private List<Object> collectSupported(Object engine) {
        List<Object> out = new ArrayList<>();
        Class<?> cursor = engine.getClass();
        while (cursor != null) {
            for (Field field : cursor.getDeclaredFields()) {
                if (!field.getType().getName().contains("VideoModel")) continue;
                try {
                    field.setAccessible(true);
                    Object model = field.get(engine);
                    if (model == null) continue;
                    Method getter = model.getClass().getMethod("getSupportResolutions");
                    Object array = getter.invoke(model);
                    if (array == null) continue;
                    int length = java.lang.reflect.Array.getLength(array);
                    for (int i = 0; i < length; i++) {
                        Object item = java.lang.reflect.Array.get(array, i);
                        if (item != null) out.add(item);
                    }
                } catch (Throwable ignored) {
                    // 字段不是 model 或取列表失败，忽略
                }
            }
            cursor = cursor.getSuperclass();
        }
        return out;
    }

    private Object pick(List<Object> supported, Object requested, Class<?> resolutionType) {
        if (!supported.isEmpty()) {
            Object best = null;
            int bestRank = -1;
            Object lowest = null;
            int lowestRank = Integer.MAX_VALUE;

            for (Object item : supported) {
                int rank = rankOf(item);
                if (rank <= 0) continue;
                if (rank <= DEFAULT_QUALITY && rank > bestRank) {
                    bestRank = rank;
                    best = item;
                }
                if (rank < lowestRank) {
                    lowestRank = rank;
                    lowest = item;
                }
            }
            if (best != null) return best;
            if (lowest != null) return lowest;
        }

        // 拿不到列表时，按枚举常量挑
        if (resolutionType.isEnum()) {
            Object best = null;
            int bestRank = -1;
            for (Object constant : resolutionType.getEnumConstants()) {
                int rank = rankOf(constant);
                if (rank > 0 && rank <= DEFAULT_QUALITY && rank > bestRank) {
                    bestRank = rank;
                    best = constant;
                }
            }
            if (best != null) return best;
        }
        return null;
    }

    /** 画质枚举 → 分辨率数值；认不出返回 -1 */
    private int rankOf(Object resolution) {
        if (resolution == null) return -1;
        String text = resolution instanceof Enum
                ? ((Enum<?>) resolution).name()
                : String.valueOf(resolution);
        String lower = text.toLowerCase();

        if (lower.contains("eightk") || lower.contains("8k")) return 8000;
        if (lower.contains("fourk") || lower.contains("4k") || lower.contains("2160")) return 4000;
        if (lower.contains("twok") || lower.contains("2k") || lower.contains("1440")) return 2000;
        if (lower.contains("extremelyhighplus") || lower.contains("1080p+")) return 1081;
        if (lower.contains("extremelyhigh") || lower.contains("1080")) return 1080;
        if (lower.contains("superhigh") || lower.contains("720")) return 720;
        if (lower.contains("h_high") || lower.contains("540")) return 540;
        if (lower.contains("l_standard") || lower.contains("240")) return 240;
        if (lower.contains("standard") || lower.contains("360")) return 360;
        if (lower.contains("high") || lower.contains("480")) return 480; // 单独 High
        return -1;
    }

    /* ======================= 倍速 ======================= */

    private void scanSpeedMethods(Class<?> clazz) {
        for (Method method : clazz.getDeclaredMethods()) {
            if (!SPEED_METHODS.contains(method.getName())) continue;
            Class<?>[] types = method.getParameterTypes();
            if (types.length != 1 || !isNumeric(types[0])) continue;

            String key = clazz.getName() + "#" + method.getName();
            if (!speedHooked.add(key)) continue;

            if (PROBE) {
                XposedBridge.log(TAG + ": [倍速挂载点] " + key + "(" + types[0].getSimpleName() + ")");
                continue;
            }
            if (DEFAULT_SPEED <= 0f) continue;

            XposedBridge.hookAllMethods(clazz, method.getName(), new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (param.args.length != 1) return;
                    Object player = param.thisObject;
                    synchronized (speedApplied) {
                        // 只强制播放器第一次设置，之后放行用户手动调速
                        if (speedApplied.containsKey(player)) return;
                        speedApplied.put(player, Boolean.TRUE);
                    }
                    Object arg = param.args[0];
                    if (arg instanceof Integer || arg instanceof Long) {
                        param.args[0] = Math.round(DEFAULT_SPEED * 100f);
                    } else {
                        param.args[0] = DEFAULT_SPEED;
                    }
                    XposedBridge.log(TAG + ": 默认倍速 " + key + " -> " + param.args[0]);
                }
            });
            XposedBridge.log(TAG + ": 已挂载倍速 " + key);
        }
    }

    private boolean isNumeric(Class<?> c) {
        return c == float.class || c == double.class || c == int.class || c == long.class
                || c == Float.class || c == Double.class || c == Integer.class || c == Long.class;
    }
}
