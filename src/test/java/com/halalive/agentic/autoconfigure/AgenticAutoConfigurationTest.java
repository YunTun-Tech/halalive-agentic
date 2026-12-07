package com.halalive.agentic.autoconfigure;

import com.halalive.agentic.blueprint.BlueprintRegistry;
import com.halalive.agentic.orchestration.react.LlmClient;
import com.halalive.agentic.orchestration.react.OpenAiLlmClient;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 自动装配：配置 → Bean；坏配置不阻塞启动。
 */
class AgenticAutoConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(AgenticAutoConfiguration.class);

    @Test
    void registersDefaultsWithoutAnyConfig() {
        runner.run(ctx -> {
            assertThat(ctx).hasSingleBean(LlmClient.class);
            assertThat(ctx).hasSingleBean(BlueprintRegistry.class);
            assertThat(ctx.getBean(LlmClient.class)).isNotInstanceOf(OpenAiLlmClient.class);
            assertThat(ctx.getBean(BlueprintRegistry.class).size()).isZero();
        });
    }

    @Test
    void loadsBlueprintsFromProperties() {
        runner.withPropertyValues(
                        "halalive.agentic.blueprints.cs-agent.mode=REACT",
                        "halalive.agentic.blueprints.cs-agent.space=cs",
                        "halalive.agentic.blueprints.trade-agent.mode=tool-calling",
                        "halalive.agentic.blueprints.trade-agent.space=trade")
                .run(ctx -> {
                    BlueprintRegistry registry = ctx.getBean(BlueprintRegistry.class);
                    assertThat(registry.size()).isEqualTo(2);
                    assertThat(registry.require("cs-agent").space()).isEqualTo("cs");
                    assertThat(registry.require("trade-agent").mode().name()).isEqualTo("TOOL_CALLING");
                });
    }

    @Test
    void buildsOpenAiClientWhenBaseUrlConfigured() {
        runner.withPropertyValues(
                        "halalive.agentic.llm.base-url=http://localhost:9999",
                        "halalive.agentic.llm.api-key=k",
                        "halalive.agentic.llm.model=qwen")
                .run(ctx -> assertThat(ctx.getBean(LlmClient.class)).isInstanceOf(OpenAiLlmClient.class));
    }

    @Test
    void badBlueprintConfigDoesNotBreakStartup() {
        runner.withPropertyValues("halalive.agentic.blueprints.bad.mode=NOT_A_MODE")
                .run(ctx -> {
                    assertThat(ctx).hasNotFailed();
                    assertThat(ctx.getBean(BlueprintRegistry.class).size()).isZero();
                });
    }
}
