/*
 * Copyright (c) 2026 HalaLive.
 */

/**
 * Self-Consistency：同题多次采样，取多数一致答案。
 *
 * <pre>
 * SelfConsistencyEngine  采样 N 次（默认 3，temperature 0.8）
 *                        → 归一化 → 多数票 → 无多数取最长并标 agreement
 * </pre>
 *
 * <p>适用：判定/分类/结论（是否进口商、HS 归类）。不适用：创作与开放式回答。</p>
 */
package com.halalive.agentic.orchestration.selfconsistency;
