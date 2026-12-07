/*
 * MIT License
 *
 * Copyright (c) 2026 halalive.com
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */


package com.halalive.agentic.dispatch;

import com.halalive.agentic.blueprint.AgentBlueprint;

/**
 * 业务侧声明自己的智能体：一个 Spring Bean 一份蓝图，启动时自动进 {@code BlueprintRegistry}。
 *
 * <pre>
 * &#64;Component
 * public class LeadGenAgent implements AgentProvider {
 *     public AgentBlueprint blueprint() {
 *         return AgentBlueprint.builder().id("crm-lead").mode(ExecutionMode.REACT)
 *                 .instructions(INSTRUCTIONS).tools(List.of(planTool, saveLeadTool)).build();
 *     }
 * }
 * </pre>
 */
public interface AgentProvider {

    /** 该智能体的声明（id 唯一，重复注册以后者为准）。 */
    AgentBlueprint blueprint();
}
