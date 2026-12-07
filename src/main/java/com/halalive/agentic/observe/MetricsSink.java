/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.observe;

import java.util.Map;

/**
 * 指标出口：把计数、耗时交给具体实现（内存 / Micrometer / Prometheus）。
 *
 * <p>框架只定义三个原语，避免把某个监控系统焊进来：</p>
 * <ul>
 *   <li>count：发生次数（成功、失败、工具调用、重规划）</li>
 *   <li>observe：一次采样（耗时、步数、字符数）</li>
 *   <li>gauge：瞬时值（队列长度、缓存条数）</li>
 * </ul>
 *
 * <p>打点必须便宜且不抛异常——监控挂了不能拖垮对话。</p>
 *
 * @author devon
 */
public interface MetricsSink {

    default void count(String name, Map<String, String> tags, long delta) {
    }

    default void observe(String name, Map<String, String> tags, double value) {
    }

    default void gauge(String name, Map<String, String> tags, double value) {
    }
}
