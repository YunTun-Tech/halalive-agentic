/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.blueprint;

import java.util.Map;

/**
 * 蓝图来源：应用层从哪读配置由它决定（tb_system_config、yml、配置中心）。
 *
 * <p>框架不连库，只约定形状：</p>
 * <pre>
 * {
 *   "cs-agent":  {"model":"qwen-max","mode":"REACT","space":"cs","tenantId":1,
 *                 "instructions":"你是 HalaLive 客服……",
 *                 "options":{"maxSteps":10,"promptCharBudget":2400}},
 *   "trade-agent": {"mode":"TOOL_CALLING","space":"trade"}
 * }
 * </pre>
 *
 * @author devon
 */
@FunctionalInterface
public interface BlueprintSource {

    /** key = 智能体 id，value = 配置项。 */
    Map<String, Map<String, Object>> load();
}
