/*
 * Copyright (c) 2026 HalaLive.
 */

/**
 * 业务接入层：把「记忆 + 模式 + 工具」收成一份蓝图，业务只描述自己，不写装配代码。
 *
 * <pre>
 * AgentBlueprint        声明：id / model / instructions / mode / space / tenant / tools / options
 * ExecutionMode         模式枚举：REACT / TOOL_CALLING / PLAN_EXECUTE / REFLECTION / SELF_CONSISTENCY / WORKFLOW
 * ModeOptions           各引擎旋钮（步数、轮数、采样数、超时、记忆预算）
 * EngineFactory         按模式造引擎（新增模式只改这里）
 * BusinessAgent         组合式：蓝图 + LlmClient → 可直接 chat
 * AbstractBusinessAgent 继承式：子类实现 id/instructions/mode/space/tools
 * </pre>
 *
 * <p>两种接入方式等价，选一种即可：组合适合运行期从配置构造，继承适合每业务一个类、IDE 可跳转。</p>
 */
package com.halalive.agentic.blueprint;
