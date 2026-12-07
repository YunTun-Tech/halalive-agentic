/*
 * Copyright (c) 2026 HalaLive.
 */

/**
 * Reflection（反思）：草稿 → 评审 → 修订，直到合格或用尽轮数。
 *
 * <pre>
 * ReflectionEngine   引擎（默认 2 轮）
 * Critic             评审器（默认 LLM；可替换成规则护栏）
 * Reviser            修订器（默认 LLM）
 * </pre>
 *
 * <p>适用：对外文案、报价说明、合规表述。代价是 N+1 次调用，按 Agent 开启，不做全局默认。</p>
 */
package com.halalive.agentic.orchestration.reflection;
