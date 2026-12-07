package com.halalive.agentic.blueprint;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 配置化接入：Map → 蓝图；注册表热重载；坏配置 fail fast。
 */
class BlueprintConfigTest {

    @Test
    void parsesFullConfigIncludingOptions() {
        AgentBlueprint bp = BlueprintConfig.from("cs-agent", Map.of(
                "model", "qwen-max",
                "mode", "react",
                "space", "cs",
                "tenantId", 1,
                "instructions", "你是 HalaLive 客服",
                "options", Map.of(
                        "maxSteps", 10,
                        "promptCharBudget", "2400",
                        "temperature", 0.3)));

        assertEquals("cs-agent", bp.id());
        assertEquals(ExecutionMode.REACT, bp.mode());
        assertEquals("cs", bp.space());
        assertEquals(1, bp.tenantId());
        assertEquals(10, bp.options().maxSteps());
        assertEquals(2400, bp.options().promptCharBudget());
        assertEquals(0.3, bp.options().temperature(), 1e-9);
    }

    @Test
    void minimalConfigGetsSafeDefaults() {
        AgentBlueprint bp = BlueprintConfig.from("trade", Map.of("mode", "TOOL_CALLING"));

        assertEquals("default", bp.model());
        assertEquals("default", bp.space());
        assertEquals(1, bp.tenantId());
        assertEquals(ModeOptions.defaults(), bp.options());
        assertTrue(bp.tools().isEmpty());
    }

    @Test
    void unknownOrMissingModeFailsWithValidList() {
        IllegalArgumentException e1 = assertThrows(IllegalArgumentException.class,
                () -> BlueprintConfig.from("x", Map.of("mode", "chain-of-thought")));
        assertTrue(e1.getMessage().contains("REACT"));
        assertTrue(e1.getMessage().contains("SELF_CONSISTENCY"));

        IllegalArgumentException e2 = assertThrows(IllegalArgumentException.class,
                () -> BlueprintConfig.from("x", Map.of()));
        assertTrue(e2.getMessage().contains("missing mode"));
    }

    @Test
    void registryReloadSwapsAllBlueprints() {
        BlueprintRegistry registry = BlueprintRegistry.empty();
        BlueprintSource source = () -> Map.of(
                "cs-agent", Map.of("mode", "REACT", "space", "cs"),
                "trade-agent", Map.of("mode", "TOOL_CALLING", "space", "trade"));

        assertEquals(2, registry.reload(source));
        assertEquals("cs", registry.require("cs-agent").space());
        assertEquals(2, registry.list().size());

        // 配置变更：新增一个、改一个
        registry.reload(() -> Map.of(
                "cs-agent", Map.of("mode", "REFLECTION", "space", "cs"),
                "retail-agent", Map.of("mode", "SELF_CONSISTENCY", "space", "retail")));

        assertEquals(2, registry.size());
        assertEquals(ExecutionMode.REFLECTION, registry.require("cs-agent").mode());
        assertTrue(registry.find("trade-agent").isEmpty(), "被删掉的配置不再存在");
        assertEquals(ExecutionMode.SELF_CONSISTENCY, registry.require("retail-agent").mode());
    }

    @Test
    void badReloadKeepsPreviousBlueprints() {
        BlueprintRegistry registry = BlueprintRegistry.empty()
                .register(BlueprintConfig.from("cs", Map.of("mode", "REACT")));

        assertThrows(IllegalArgumentException.class,
                () -> registry.reload(() -> Map.of("bad", Map.of("mode", "NOPE"))));

        assertEquals(1, registry.size(), "解析失败不清空旧配置");
        assertEquals(ExecutionMode.REACT, registry.require("cs").mode());
    }

    @Test
    void batchParseRejectsWholeConfigOnOneBadEntry() {
        Map<String, Map<String, Object>> cfg = new HashMap<>();
        cfg.put("ok", Map.of("mode", "REACT"));
        cfg.put("bad", Map.of("mode", "nonsense"));

        assertThrows(IllegalArgumentException.class, () -> BlueprintConfig.fromAll(cfg));
        assertEquals(1, BlueprintConfig.fromAll(Map.of("ok", Map.of("mode", "REACT"))).size());
    }

    @Test
    void numbersAsStringsAreTolerated() {
        AgentBlueprint bp = BlueprintConfig.from("x", Map.of(
                "mode", "PLAN_EXECUTE",
                "tenantId", "7",
                "options", Map.of("maxPlanSteps", "20", "samples", "5")));

        assertEquals(7, bp.tenantId());
        assertEquals(20, bp.options().maxPlanSteps());
        assertEquals(5, bp.options().samples());
    }
}
