/*
 * Copyright (c) 2026 HalaLive.
 */

/**
 * 运行轨迹：回答"这一轮为什么这么答"。
 *
 * <pre>
 * AgentTrace            一条轨迹：输入/输出/步数/工具/ token/成败/耗时
 * TraceRecorder         出口（内存 / MySQL / 日志）
 * InMemoryTraceRecorder 环形缓冲，本地与单测
 * TracingEngine         装饰器：包任意 AgentEngine
 * </pre>
 *
 * <p>与指标的分工：指标看趋势，轨迹看个案；轨迹不含全量消息，避免敏感内容落库。</p>
 */
package com.halalive.agentic.trace;
