/*
 * Copyright (c) 2026 HalaLive.
 */

/**
 * Plan-and-Execute：先规划、再执行、失败重规划。
 *
 * <pre>
 * Planner           规划器（LlmPlanner：让模型输出步骤 JSON）
 * StepExecutor      步骤执行器（ReActStepExecutor：每步一次 ReAct）
 * PlanExecuteEngine 引擎：步骤上限、重规划上限、记忆注入、执行记录
 * Plan / PlanStep   计划与步骤
 * </pre>
 *
 * <p>分界：路径不确定、边走边看 → ReAct；路径大致清楚、要交代给人 → Plan-and-Execute。</p>
 */
package com.halalive.agentic.orchestration.plan;
