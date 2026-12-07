/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.guardrail;

/**
 * 护栏：对输入或输出做检查，可放行、拦截、改写。
 *
 * <p>框架只定义协议，规则由业务实现——例如「认证表述」「功效宣称」「PII」，
 * 这些词表与判定逻辑属于业务知识，不该出现在框架里。</p>
 *
 * @author devon
 */
public interface Guardrail {

    /** 检查阶段。 */
    enum Stage {
        /** 用户输入进入模型之前。 */
        INPUT,
        /** 模型输出返回用户之前。 */
        OUTPUT
    }

    /** 结论类型。 */
    enum Verdict {
        PASS,
        BLOCK,
        REWRITE
    }

    /**
     * @param verdict 结论
     * @param text    改写后的文本（REWRITE 时有效，其它为 null）
     * @param reason  原因（BLOCK/REWRITE 时给人看）
     */
    record Decision(Verdict verdict, String text, String reason) {

        public static Decision pass() {
            return new Decision(Verdict.PASS, null, null);
        }

        public static Decision block(String reason) {
            return new Decision(Verdict.BLOCK, null, reason);
        }

        public static Decision rewrite(String text, String reason) {
            return new Decision(Verdict.REWRITE, text, reason);
        }

        public boolean isPass() {
            return verdict == Verdict.PASS;
        }
    }

    Decision check(Stage stage, String text);

    /** 默认放行。 */
    static Guardrail passThrough() {
        return (stage, text) -> Decision.pass();
    }
}
