/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.protocol.toolcalling;

import com.halalive.agentic.capability.Tool;
import com.halalive.agentic.capability.ToolRegistry;

import java.util.List;

/**
 * 标准协议②：工具来源 SPI —— 把「一批工具」接进框架的 {@code ToolRegistry}。
 *
 * <p>本地工具走 {@code @AgenticTool} + {@code ToolAutoRegistration}；外部来源（MCP server、远端 A2A
 * 智能体暴露的能力）实现本接口，由宿主在启动/刷新时调用 {@link #registerInto(ToolRegistry)}，
 * 之后与本地工具一样参与工具调用、审批、限流与轨迹记录。</p>
 *
 * @author devon
 */
public interface ToolSource {

    /** 来源标识（如 MCP server 名），用于日志与工具 tag。 */
    String name();

    /** 发现当前可用工具（失败应抛异常或返回空清单，由实现约定并记日志）。 */
    List<Tool> discover();

    /** 幂等注册到工具注册表（同名覆盖）。 */
    default void registerInto(ToolRegistry registry) {
        discover().forEach(registry::register);
    }
}
