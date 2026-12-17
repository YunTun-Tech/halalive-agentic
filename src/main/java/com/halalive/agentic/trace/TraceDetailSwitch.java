package com.halalive.agentic.trace;

import java.util.function.BooleanSupplier;

/**
 * 明细采集的动态开关（框架层）。
 *
 * <p>框架默认用构造时传入的 {@code detailEnabled} 常量；业务宿主（admin）可以在启动时把
 * 一个动态 supplier 绑上来，让「全局明细采集开关」改配置后立即生效、无需重启。
 * 没有绑定时行为与原来完全一致（走构造参数）。</p>
 */
public final class TraceDetailSwitch {

    private static volatile BooleanSupplier supplier;

    private TraceDetailSwitch() {
    }

    /** 绑定动态开关；传 null 可解绑回到构造参数默认。 */
    public static void setSupplier(BooleanSupplier s) {
        supplier = s;
    }

    /** 当前是否开启明细采集：有动态 supplier 用它，异常或未绑定回落静态默认值。 */
    public static boolean isEnabled(boolean fallback) {
        BooleanSupplier s = supplier;
        if (s == null) {
            return fallback;
        }
        try {
            return s.getAsBoolean();
        } catch (RuntimeException e) {
            return fallback;
        }
    }
}
