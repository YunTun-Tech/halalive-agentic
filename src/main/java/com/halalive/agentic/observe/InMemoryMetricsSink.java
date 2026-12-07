/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.observe;

import java.util.Collections;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

/**
 * 内存指标实现：单测与本地排查用，可导出快照。
 *
 * <p>键 = name + tags 排序拼接，值 = 累加计数 / 采样列表（保留原始值以便算分位）。</p>
 *
 * @author devon
 */
public final class InMemoryMetricsSink implements MetricsSink {

    private final Map<String, LongAdder> counters = new ConcurrentHashMap<>();
    private final Map<String, Double> gauges = new ConcurrentHashMap<>();
    private final Map<String, java.util.List<Double>> samples = new ConcurrentHashMap<>();

    @Override
    public void count(String name, Map<String, String> tags, long delta) {
        counters.computeIfAbsent(key(name, tags), k -> new LongAdder()).add(delta);
    }

    @Override
    public void observe(String name, Map<String, String> tags, double value) {
        samples.computeIfAbsent(key(name, tags), k -> java.util.Collections.synchronizedList(new java.util.ArrayList<>()))
                .add(value);
    }

    @Override
    public void gauge(String name, Map<String, String> tags, double value) {
        gauges.put(key(name, tags), value);
    }

    public long counter(String name, Map<String, String> tags) {
        LongAdder adder = counters.get(key(name, tags));
        return adder == null ? 0 : adder.sum();
    }

    public java.util.List<Double> samples(String name, Map<String, String> tags) {
        return samples.getOrDefault(key(name, tags), java.util.List.of());
    }

    public Double gauge(String name, Map<String, String> tags) {
        return gauges.get(key(name, tags));
    }

    public Map<String, Long> counters() {
        Map<String, Long> out = new java.util.LinkedHashMap<>();
        counters.forEach((k, v) -> out.put(k, v.sum()));
        return Collections.unmodifiableMap(out);
    }

    public void clear() {
        counters.clear();
        gauges.clear();
        samples.clear();
    }

    static String key(String name, Map<String, String> tags) {
        if (tags == null || tags.isEmpty()) {
            return name;
        }
        return name + "{" + tags.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(e -> e.getKey() + "=" + e.getValue())
                .reduce((a, b) -> a + "," + b)
                .orElse("") + "}";
    }
}
