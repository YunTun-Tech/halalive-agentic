/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.memory.extract;

import com.halalive.agentic.memory.enums.MemorySemanticType;
import com.halalive.agentic.memory.enums.MemorySourceType;

/**
 * 抽取出的候选记忆（尚未过闸门、尚未落库）。
 *
 * @param key         白名单语义键
 * @param meaning     意义类型
 * @param value       正文（原文，不翻译）
 * @param source      认知来源
 * @param confidenceK 置信度千分制
 * @param evidence    证据（会话 ID / 原句片段）
 *
 * @author devon
 */
public record MemoryCandidate(String key,
                              MemorySemanticType meaning,
                              String value,
                              MemorySourceType source,
                              int confidenceK,
                              String evidence) {
}
