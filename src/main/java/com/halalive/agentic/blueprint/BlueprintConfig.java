/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.blueprint;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 把配置 Map 解析成 {@link AgentBlueprint}：业务侧只维护配置，不写装配代码。
 *
 * <p>约定：缺省即合理默认（model=default、space=default、tenant=1、options=defaults）；
 * 唯一强制项是 {@code mode}，因为模式决定用哪个引擎。</p>
 *
 * <p>数字兼容 Integer / Long / String（配置中心经常返回字符串）。</p>
 *
 * @author devon
 */
public final class BlueprintConfig {

    private BlueprintConfig() {
    }

    public static AgentBlueprint from(String id, Map<String, Object> raw) {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("blueprint id is required");
        }
        Map<String, Object> cfg = raw == null ? Map.of() : raw;

        ExecutionMode mode = parseMode(cfg.get("mode"), id);
        AgentBlueprint.Builder builder = AgentBlueprint.builder()
                .id(id)
                .model(str(cfg, "model", "default"))
                .instructions(str(cfg, "instructions", ""))
                .mode(mode)
                .space(str(cfg, "space", "default"))
                .tenantId(num(cfg.get("tenantId"), 1))
                .options(parseOptions(cfg.get("options")));
        return builder.build();
    }

    static ExecutionMode parseMode(Object value, String id) {
        if (value == null) {
            throw new IllegalArgumentException("blueprint '" + id + "' missing mode; valid: "
                    + Arrays.toString(ExecutionMode.values()));
        }
        String s = String.valueOf(value).trim().toUpperCase(Locale.ROOT).replace('-', '_');
        try {
            return ExecutionMode.valueOf(s);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("blueprint '" + id + "' has unknown mode '" + value
                    + "'; valid: " + Arrays.toString(ExecutionMode.values()));
        }
    }

    @SuppressWarnings("unchecked")
    static ModeOptions parseOptions(Object raw) {
        if (!(raw instanceof Map<?, ?> map)) {
            return ModeOptions.defaults();
        }
        Map<String, Object> m = (Map<String, Object>) map;
        ModeOptions d = ModeOptions.defaults();
        return new ModeOptions(
                (int) num(m.get("maxSteps"), d.maxSteps()),
                (int) num(m.get("toolRounds"), d.toolRounds()),
                (int) num(m.get("maxPlanSteps"), d.maxPlanSteps()),
                (int) num(m.get("maxReplans"), d.maxReplans()),
                (int) num(m.get("reflectRounds"), d.reflectRounds()),
                (int) num(m.get("samples"), d.samples()),
                dbl(m.get("temperature"), d.temperature()),
                num(m.get("toolTimeoutMs"), d.toolTimeoutMs()),
                (int) num(m.get("promptCharBudget"), d.promptCharBudget()));
    }

    private static String str(Map<String, Object> cfg, String key, String fallback) {
        Object v = cfg.get(key);
        return v == null || String.valueOf(v).isBlank() ? fallback : String.valueOf(v);
    }

    private static long num(Object v, long fallback) {
        if (v == null) {
            return fallback;
        }
        if (v instanceof Number n) {
            return n.longValue();
        }
        try {
            return Long.parseLong(String.valueOf(v).trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static double dbl(Object v, double fallback) {
        if (v == null) {
            return fallback;
        }
        if (v instanceof Number n) {
            return n.doubleValue();
        }
        try {
            return Double.parseDouble(String.valueOf(v).trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /** 批量解析；单个失败即整批失败（配置错误不该带病上线）。 */
    public static List<AgentBlueprint> fromAll(Map<String, Map<String, Object>> configs) {
        return configs.entrySet().stream()
                .map(e -> from(e.getKey(), e.getValue()))
                .toList();
    }
}
