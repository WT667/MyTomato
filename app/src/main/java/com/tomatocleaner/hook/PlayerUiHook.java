package com.tomatocleaner.hook;

import android.app.Activity;
import android.content.Context;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * 红果播放页 UI 增强 v2。
 *
 * v2 依据 HGModule 源码定位到两个「包名不混淆」的关键点，替换掉 v1 里的纯 UI 猜测：
 *  1. 状态栏高度：com.dragon.read.base.ui.util.StatusBarUtil#getStatusHeight()
 *                com.bytedance.ies.uikit.statusbar.StatusBarUtils#getStatusBarHeight(Context)
 *     返回 0 让宿主自己把布局收缩，比强改 Window 属性更干净（避免控件被状态栏压住）。
 *  2. 评论区：宿主把评论面板走「事件总线」打开，事件名 show_comment_dialog，
 *     承载类包路径 com.dragon.read.component.shortvideo.impl.inject.view.*，签名 (Bundle, String)。
 *     这里用「前缀匹配 + 方法签名」自动发现，不写死混淆类名。
 */
public final class PlayerUiHook {

    private static final String TAG = "Tomato-PlayerUI";

    /* ================= 可调配置 ================= */

    public static boolean HIDE_STATUS_BAR = true;
    public static boolean HIDE_NAV_BAR = true;
    public static float CONTROL_ALPHA = 1.0f;
    public static boolean DOUBLE_TAP = true;

    private static final long DOUBLE_TAP_INTERVAL_MS = 320L;
    private static final float DOUBLE_TAP_SLOP_DP = 80f;

    /** 播放页 Activity 类名关键词 */
    private static final String[] PLAYER_HINTS = {
            "player", "video", "short", "feed", "detail", "series"
    };

    /** 宿主状态栏工具类（源码定位所得，包名不混淆） */
    private static final String STATUS_UTIL = "com.dragon.read.base.ui.util.StatusBarUtil";
    private static final String UIKIT_STATUS_UTIL = "com.bytedance.ies.uikit.statusbar.StatusBarUtils";

    /** 评论事件总线所在包（末尾类名混淆，但包路径稳定） */
    private static final String AGENCY_PREFIX =
            "com.dragon.read.component.shortvideo.impl.inject.view.";
    private static final String COMMENT_EVENT = "show_comment_dialog";

    private final XC_LoadPackage.LoadPackageParam lpparam;
    private final Handler main = new Handler(Looper.getMainLooper());

    private final WeakHashMap<Activity, Long> lastDownTime = new WeakHashMap<>();
    private final WeakHashMap<Activity, float[]> lastDownPos = new WeakHashMap<>();
    private final WeakHashMap<Activity, List<Object[]>> clearedViews = new WeakHashMap<>();
    private final WeakHashMap<View, Boolean> touchInstalled = new WeakHashMap<>();

    /** 被发现的评论事件总线实例 */
    private final CopyOnWriteArrayList<WeakReference<Object>> agencies = new CopyOnWriteArrayList<>();
    private final Set<String> hookedAgencyClasses = ConcurrentHashMap.newKeySet();

    public PlayerUiHook(XC_LoadPackage.LoadPackageParam lpparam) {
        this.lpparam = lpparam;
    }

    public void start() {
        hookStatusBarHeight();
        hookLifecycle();
        hookCommentAgency();
        XposedBridge.log(TAG + ": 已挂载");
    }

    /* ======================= 1. 状态栏高度归零 ======================= */

    private void hookStatusBarHeight() {
        if (!HIDE_STATUS_BAR) return;
        zeroMethod(STATUS_UTIL, "getStatusHeight");
        zeroMethod(UIKIT_STATUS_UTIL, "getStatusBarHeight", Context.class);
    }

    private void zeroMethod(String className, String methodName, Class<?>... params) {
        try {
            Class<?> clazz = XposedHelpers.findClass(className, lpparam.classLoader);
            Object[] args = new Object[params.length + 1];
            System.arraycopy(params, 0, args, 0, params.length);
            args[params.length] = new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    param.setResult(0);
                }
            };
            XposedHelpers.findAndHookMethod(clazz, methodName, args);
            XposedBridge.log(TAG + ": 状态栏高度归零 " + className + "#" + methodName);
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": " + className + " 不可用(" + t.getClass().getSimpleName() + ")");
        }
    }

    /* ======================= 2. 页面生命周期 ======================= */

    private void hookLifecycle() {
        XposedBridge.hookAllMethods(Activity.class, "onCreate", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                Activity act = (Activity) param.thisObject;
                if (!isPlayerActivity(act)) return;
                main.post(() -> {
                    applyImmersive(act);
                    installTouch(act);
                    applyControlAlpha(act);
                });
            }
        });

        XposedBridge.hookAllMethods(Activity.class, "onResume", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                Activity act = (Activity) param.thisObject;
                if (!isPlayerActivity(act)) return;
                main.post(() -> {
                    applyImmersive(act);
                    applyControlAlpha(act);
                });
            }
        });
    }

    private boolean isPlayerActivity(Activity act) {
        String name = act.getClass().getName().toLowerCase();
        for (String hint : PLAYER_HINTS) {
            if (name.contains(hint)) return true;
        }
        return false;
    }

    private void applyImmersive(Activity act) {
        Window window = act.getWindow();
        if (window == null) return;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false);
            WindowInsetsController controller = window.getInsetsController();
            if (controller != null) {
                if (HIDE_STATUS_BAR) controller.hide(WindowInsets.Type.statusBars());
                if (HIDE_NAV_BAR) controller.hide(WindowInsets.Type.navigationBars());
                controller.setSystemBarsBehavior(
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            View decor = window.getDecorView();
            int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY;
            if (HIDE_STATUS_BAR) {
                flags |= View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN;
            }
            if (HIDE_NAV_BAR) {
                flags |= View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
            }
            decor.setSystemUiVisibility(flags);
        }

        // 手势条透明 + 关闭对比底色（对齐 HGModule 的 applyBottomEdgeToEdge）
        try {
            window.setNavigationBarColor(android.graphics.Color.TRANSPARENT);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                window.setNavigationBarContrastEnforced(false);
            }
        } catch (Throwable ignored) {
            // 部分 ROM 不允许修改导航栏属性
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            window.getDecorView().requestApplyInsets();
        }
    }

    /* ======================= 3. 控件透明度 ======================= */

    private void applyControlAlpha(Activity act) {
        if (CONTROL_ALPHA >= 1.0f) return;
        View host = findVideoHost(act.getWindow().getDecorView());
        if (host == null) return;
        ViewParent parent = host.getParent();
        if (!(parent instanceof ViewGroup)) return;
        ViewGroup container = (ViewGroup) parent;
        for (int i = 0; i < container.getChildCount(); i++) {
            View child = container.getChildAt(i);
            if (child == host) continue;
            child.setAlpha(CONTROL_ALPHA);
        }
    }

    /* ======================= 4. 双击手势 ======================= */

    private void installTouch(Activity act) {
        if (!DOUBLE_TAP) return;
        Window window = act.getWindow();
        if (window == null) return;
        final View decor = window.getDecorView();
        if (decor == null) return;

        synchronized (touchInstalled) {
            if (touchInstalled.containsKey(decor)) return;
            touchInstalled.put(decor, Boolean.TRUE);
        }

        decor.setOnTouchListener((v, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                onDown(act, event);
            }
            return false;
        });
    }

    private void onDown(Activity act, MotionEvent event) {
        long now = event.getEventTime();
        float x = event.getRawX();
        float y = event.getRawY();
        float slop = DOUBLE_TAP_SLOP_DP * act.getResources().getDisplayMetrics().density;

        Long prevTime = lastDownTime.get(act);
        float[] prevPos = lastDownPos.get(act);

        if (prevTime != null && prevPos != null && now - prevTime <= DOUBLE_TAP_INTERVAL_MS) {
            if (Math.abs(x - prevPos[0]) < slop && Math.abs(y - prevPos[1]) < slop) {
                lastDownTime.remove(act);
                lastDownPos.remove(act);
                onDoubleTap(act, x);
                return;
            }
        }
        lastDownTime.put(act, now);
        lastDownPos.put(act, new float[]{x, y});
    }

    private void onDoubleTap(Activity act, float rawX) {
        View decor = act.getWindow().getDecorView();
        int width = decor.getWidth();
        if (width <= 0) width = act.getResources().getDisplayMetrics().widthPixels;

        if (rawX < width / 2f) {
            toggleClearScreen(act);
        } else {
            if (!sendCommentEvent()) {
                XposedBridge.log(TAG + ": 评论事件未发出，退回恢复显示");
                if (clearedViews.containsKey(act)) toggleClearScreen(act);
            }
        }
    }

    /* ---------- 清屏 ---------- */

    private void toggleClearScreen(Activity act) {
        List<Object[]> saved = clearedViews.get(act);
        if (saved != null) {
            for (Object[] entry : saved) {
                View target = (View) entry[0];
                if (target != null) target.setAlpha((Float) entry[1]);
            }
            clearedViews.remove(act);
            XposedBridge.log(TAG + ": 恢复显示");
            return;
        }

        List<Object[]> collected = new ArrayList<>();
        hideOverlayLayers(act.getWindow().getDecorView(), collected);
        if (collected.isEmpty()) {
            XposedBridge.log(TAG + ": 未找到可隐藏的播放控件层");
            return;
        }
        clearedViews.put(act, collected);
        XposedBridge.log(TAG + ": 清屏，隐藏 " + collected.size() + " 个视图");
    }

    private void hideOverlayLayers(View view, List<Object[]> collected) {
        if (!(view instanceof ViewGroup)) return;
        ViewGroup group = (ViewGroup) view;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (isVideoView(child)) {
                hideSiblings(group, child, collected);
            } else {
                hideOverlayLayers(child, collected);
            }
        }
    }

    private void hideSiblings(ViewGroup parent, View videoView, List<Object[]> collected) {
        for (int i = 0; i < parent.getChildCount(); i++) {
            View sibling = parent.getChildAt(i);
            if (sibling == videoView) continue;
            float original = sibling.getAlpha();
            if (original > 0f) {
                collected.add(new Object[]{sibling, original});
                sibling.setAlpha(0f);
            }
        }
    }

    private boolean isVideoView(View view) {
        String name = view.getClass().getName();
        return name.contains("SurfaceView") || name.contains("TextureView");
    }

    /* ======================= 5. 评论区（事件总线） ======================= */

    private void hookCommentAgency() {
        if (!DOUBLE_TAP) return;
        try {
            XposedHelpers.findAndHookMethod(ClassLoader.class, "loadClass", String.class,
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            Object result = param.getResult();
                            if (!(result instanceof Class)) return;
                            Class<?> clazz = (Class<?>) result;
                            String name = clazz.getName();
                            if (!name.startsWith(AGENCY_PREFIX)) return;
                            if (!hookedAgencyClasses.add(name)) return;
                            hookAgencyMethods(clazz);
                        }
                    });
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": 事件总线挂载失败 " + t);
        }
    }

    private void hookAgencyMethods(Class<?> clazz) {
        for (Method method : clazz.getDeclaredMethods()) {
            Class<?>[] types = method.getParameterTypes();
            if (types.length != 2) continue;
            if (types[0] != Bundle.class || types[1] != String.class) continue;

            XposedBridge.log(TAG + ": 发现事件总线 " + clazz.getName() + "#" + method.getName());
            XposedBridge.hookAllMethods(clazz, method.getName(), new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    remember(param.thisObject);
                }
            });
        }
    }

    private void remember(Object agency) {
        if (agency == null) return;
        for (WeakReference<Object> ref : agencies) {
            if (ref.get() == agency) return;
        }
        agencies.add(new WeakReference<>(agency));
    }

    private boolean sendCommentEvent() {
        for (WeakReference<Object> ref : agencies) {
            Object agency = ref.get();
            if (agency == null) {
                agencies.remove(ref);
                continue;
            }
            try {
                Method event = findEventMethod(agency.getClass());
                if (event == null) continue;
                event.setAccessible(true);
                event.invoke(agency, new Bundle(), COMMENT_EVENT);
                XposedBridge.log(TAG + ": 已发送评论事件 via " + agency.getClass().getSimpleName());
                return true;
            } catch (Throwable t) {
                XposedBridge.log(TAG + ": 评论事件失败 " + t);
            }
        }
        return false;
    }

    private Method findEventMethod(Class<?> clazz) {
        Class<?> cursor = clazz;
        while (cursor != null) {
            for (Method method : cursor.getDeclaredMethods()) {
                Class<?>[] types = method.getParameterTypes();
                if (types.length == 2 && types[0] == Bundle.class && types[1] == String.class) {
                    return method;
                }
            }
            cursor = cursor.getSuperclass();
        }
        return null;
    }

    /* ======================= 工具 ======================= */

    private View findVideoHost(View root) {
        Deque<View> queue = new ArrayDeque<>();
        queue.add(root);
        while (!queue.isEmpty()) {
            View current = queue.poll();
            if (isVideoView(current)) {
                ViewParent parent = current.getParent();
                return parent instanceof View ? (View) parent : null;
            }
            if (current instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) current;
                for (int i = 0; i < group.getChildCount(); i++) {
                    queue.add(group.getChildAt(i));
                }
            }
        }
        return null;
    }
}
