/*
 * Copyright (c) 2026 HalaLive.
 */

/**
 * Spring 自动装配：配置 → Bean。
 *
 * <pre>
 * AgenticProperties         halalive.agentic.*（llm 接入 + blueprints）
 * AgenticAutoConfiguration  LlmClient / BlueprintRegistry / MetricsSink
 * </pre>
 *
 * <p>注册在 META-INF/spring.factories；所有 Bean 都 @ConditionalOnMissingBean，业务可覆盖。</p>
 */
package com.halalive.agentic.autoconfigure;
