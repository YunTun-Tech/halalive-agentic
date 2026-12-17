/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.autoconfigure;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 框架配置：模型接入 + 蓝图。
 *
 * <pre>
 * halalive:
 *   agentic:
 *     llm:
 *       base-url: https://dashscope.aliyuncs.com/compatible-mode/v1
 *       api-key: sk-xxx
 *       model: qwen-max
 *     blueprints:
 *       cs-agent:
 *         mode: REACT
 *         space: cs
 *         instructions: 你是 HalaLive 智能客服
 * </pre>
 *
 * @author devon
 */
@Data
@ConfigurationProperties(prefix = "halalive.agentic")
public class AgenticProperties {

    private Llm llm = new Llm();

    /** 智能体蓝图：id → 配置项（见 BlueprintConfig）。 */
    private Map<String, Map<String, Object>> blueprints = new LinkedHashMap<>();

    /** 追踪配置。 */
    private Trace trace = new Trace();

    @Data
    public static class Trace {
        /** 头部采样比例 0–1（ERROR span 无论采样与否都保留）。 */
        private double sampleRatio = 1.0;
        /** 全局执行明细采集（默认关；单次回放可通过 extensions 强制）。 */
        private boolean detailEnabled = false;
    }

    @Data
    public static class Llm {
        /** OpenAI 兼容端点；为空则用回声客户端（仅本地联调）。 */
        private String baseUrl = "";
        private String apiKey = "";
        private String model = "default";
        /** 单次调用超时（毫秒）。 */
        private long timeoutMs = 30_000;
        /** 429/5xx 重试次数。 */
        private int maxRetries = 2;
    }
}
