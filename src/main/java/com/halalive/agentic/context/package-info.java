/*
 * Copyright (c) 2026 HalaLive.
 */

/**
 * 上下文预算：保证长会话不超窗。
 *
 * <pre>
 * TokenEstimator    字符级 token 粗估（CJK/拉丁分别折算）
 * ContextBudget     预算：总 token、必留最近条数、单条工具观察上限
 * ContextAssembler  system + 最近历史 + 当前输入，按预算裁剪
 * </pre>
 *
 * <p>只做裁剪，不做摘要——摘要要调模型、花钱，属于业务决策。</p>
 */
package com.halalive.agentic.context;
