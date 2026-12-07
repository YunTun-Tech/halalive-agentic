/*
 * Copyright (c) 2026 HalaLive.
 */

/**
 * 基准测试：用例集 + 通过率 + 耗时分布，用于 prompt/模型/模式变更前后的对比。
 *
 * <pre>
 * BenchmarkCase    用例：id + 输入 + 必须包含的片段
 * BenchmarkRunner  执行：可重复 N 次，输出逐条结果与 p50/p95
 * BenchmarkReport  报告：markdown 表格，可直接贴 PR/文档
 * </pre>
 *
 * <p>与单元测试的分工：单测验证逻辑正确，基准验证效果与成本。</p>
 */
package com.halalive.agentic.bench;
