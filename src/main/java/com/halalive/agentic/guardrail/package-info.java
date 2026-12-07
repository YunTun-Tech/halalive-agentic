/*
 * Copyright (c) 2026 HalaLive.
 */

/**
 * 护栏：输入/输出检查的抽象。规则由业务实现，框架只定义协议与接入点。
 *
 * <pre>
 * Guardrail            check(stage, text) → PASS / BLOCK / REWRITE
 * GuardrailChain       按顺序串联，首个 BLOCK 终止
 * GuardedEngine        装饰器：输入先审、输出再审
 * GuardrailCritic      接到 Reflection 评审位（规则先行，模型复审）
 * </pre>
 */
package com.halalive.agentic.guardrail;
