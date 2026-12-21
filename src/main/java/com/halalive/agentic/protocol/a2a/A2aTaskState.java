/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.protocol.a2a;

/**
 * 标准协议④：A2A 任务状态（对齐 A2A 规范的 TaskState）。
 *
 * @author devon
 */
public enum A2aTaskState {
    SUBMITTED,
    WORKING,
    INPUT_REQUIRED,
    COMPLETED,
    CANCELED,
    FAILED,
    REJECTED,
    AUTH_REQUIRED,
    UNKNOWN
}
