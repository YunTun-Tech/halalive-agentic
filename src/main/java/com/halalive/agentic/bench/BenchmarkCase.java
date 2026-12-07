/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.bench;

/**
 * 一条基准用例：输入 + 判定条件。
 *
 * <p>判定不用精确字符串（模型输出有随机性），用「必须包含」的关键片段——
 * 能覆盖"有没有答到点上"，又不会被措辞差异卡住。</p>
 *
 * @param id             用例 id（报告里对齐）
 * @param input          用户输入
 * @param expectContains 期望包含的片段；空表示只判执行成功
 *
 * @author devon
 */
public record BenchmarkCase(String id, String input, String expectContains) {

    public BenchmarkCase(String id, String input) {
        this(id, input, "");
    }

    public boolean expectsContent() {
        return expectContains != null && !expectContains.isBlank();
    }
}
