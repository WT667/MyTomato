package com.tomatocleaner.api;

import java.lang.reflect.Member;

/**
 * 兼容旧式 Xposed 的 XC_MethodHook 写法（libxposed API 102 没有这个类）。
 *
 * 语义保持一致：before 阶段调用 setResult 会跳过原方法，after 阶段调用
 * setResult 会覆盖返回值；直接改写 args 会以新参数继续执行原方法。
 */
public abstract class XC_MethodHook {

    public static class MethodHookParam {
        public Member method;
        public Object thisObject;
        public Object[] args;

        Object result;
        boolean hasResult;

        public Object getResult() {
            return result;
        }

        public void setResult(Object value) {
            this.result = value;
            this.hasResult = true;
        }

        public Object getObjectExtra(String key) {
            return null;
        }

        public void setObjectExtra(String key, Object value) {
        }
    }

    protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
    }

    protected void afterHookedMethod(MethodHookParam param) throws Throwable {
    }
}
