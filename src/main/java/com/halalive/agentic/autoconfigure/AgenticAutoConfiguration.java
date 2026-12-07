/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.autoconfigure;

import com.halalive.agentic.blueprint.AgentBlueprint;
import com.halalive.agentic.blueprint.BlueprintConfig;
import com.halalive.agentic.blueprint.BlueprintRegistry;
import com.halalive.agentic.observe.InMemoryMetricsSink;
import com.halalive.agentic.observe.MetricsSink;
import com.halalive.agentic.orchestration.react.LlmClient;
import com.halalive.agentic.orchestration.react.OpenAiLlmClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;
import java.util.List;

/**
 * 自动装配：业务侧只需配 {@code halalive.agentic.*}，不写装配代码。
 *
 * <p>产出四个 Bean：</p>
 * <ul>
 *   <li>{@link LlmClient}：OpenAI 兼容实现；未配 baseUrl 时退化为回声客户端</li>
 *   <li>{@link BlueprintRegistry}：从配置加载蓝图，坏配置只在启动时告警、不阻塞应用</li>
 *   <li>{@link MetricsSink}：默认内存实现，可被业务覆盖</li>
 *   <li>{@link AgenticProperties}：配置绑定</li>
 * </ul>
 *
 * @author devon
 */
@Configuration
@EnableConfigurationProperties(AgenticProperties.class)
public class AgenticAutoConfiguration {

    private static final Logger log = LoggerFactory.getLogger(AgenticAutoConfiguration.class);

    @Bean
    @ConditionalOnMissingBean
    public LlmClient agenticLlmClient(AgenticProperties properties) {
        AgenticProperties.Llm llm = properties.getLlm();
        if (llm.getBaseUrl() == null || llm.getBaseUrl().isBlank()) {
            log.warn("[agentic] halalive.agentic.llm.base-url is empty; using echo client (dev only)");
            return request -> {
                String last = request.messages().isEmpty() ? ""
                        : request.messages().get(request.messages().size() - 1).content();
                return new LlmClient.ChatResponse("（未配置模型）" + last, List.of(), 0, 0);
            };
        }
        return new OpenAiLlmClient(llm.getBaseUrl(), llm.getApiKey(), llm.getModel(),
                Duration.ofMillis(llm.getTimeoutMs()), llm.getMaxRetries());
    }

    @Bean
    @ConditionalOnMissingBean
    public BlueprintRegistry agenticBlueprintRegistry(AgenticProperties properties) {
        BlueprintRegistry registry = BlueprintRegistry.empty();
        try {
            List<AgentBlueprint> blueprints = BlueprintConfig.fromAll(properties.getBlueprints());
            blueprints.forEach(registry::register);
            log.info("[agentic] blueprints: {}", registry.list().stream().map(AgentBlueprint::id).toList());
        } catch (RuntimeException e) {
            log.error("[agentic] blueprint config invalid, registry left empty: {}", e.getMessage());
        }
        return registry;
    }

    @Bean
    @ConditionalOnMissingBean
    public MetricsSink agenticMetricsSink() {
        return new InMemoryMetricsSink();
    }
}
