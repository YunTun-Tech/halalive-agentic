/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.blueprint;

/**
 * 模式参数：把各引擎的旋钮收成一个对象，业务只改自己关心的几项。
 *
 * <p>默认值按"客服/外贸对话"的常见量级取，偏保守（省钱、省时）；
 * 深度任务（背调）按需调大 maxSteps / maxPlanSteps。</p>
 *
 * @param maxSteps         ReAct 单轮最大步数
 * @param toolRounds       Function Calling 最大轮数
 * @param maxPlanSteps     计划最多几步
 * @param maxReplans       失败后最多重规划几次
 * @param reflectRounds    反思最多几轮
 * @param samples          自一致性采样次数
 * @param temperature      采样温度
 * @param toolTimeoutMs    单次工具超时
 * @param promptCharBudget 记忆注入提示词的字数上限
 *
 * @author devon
 */
public record ModeOptions(int maxSteps,
                          int toolRounds,
                          int maxPlanSteps,
                          int maxReplans,
                          int reflectRounds,
                          int samples,
                          double temperature,
                          long toolTimeoutMs,
                          int promptCharBudget) {

    public ModeOptions {
        maxSteps = maxSteps <= 0 ? 8 : maxSteps;
        toolRounds = toolRounds <= 0 ? 2 : toolRounds;
        maxPlanSteps = maxPlanSteps <= 0 ? 12 : maxPlanSteps;
        maxReplans = Math.max(0, maxReplans);
        reflectRounds = reflectRounds <= 0 ? 2 : reflectRounds;
        samples = samples <= 0 ? 3 : samples;
        toolTimeoutMs = toolTimeoutMs <= 0 ? 60_000 : toolTimeoutMs;
        promptCharBudget = promptCharBudget <= 0 ? 2200 : promptCharBudget;
    }

    /** 对话型默认值。 */
    public static ModeOptions defaults() {
        return new ModeOptions(8, 2, 12, 2, 2, 3, 0.2, 60_000, 2200);
    }

    /** 深度任务：更多步数、更大预算。 */
    public static ModeOptions deep() {
        return new ModeOptions(12, 3, 20, 3, 3, 5, 0.2, 120_000, 3200);
    }

    public ModeOptions withPromptBudget(int budget) {
        return new ModeOptions(maxSteps, toolRounds, maxPlanSteps, maxReplans,
                reflectRounds, samples, temperature, toolTimeoutMs, budget);
    }
}
