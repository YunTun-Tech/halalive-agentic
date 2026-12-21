/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.protocol.a2a;

import lombok.Builder;
import lombok.Data;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * 标准协议④：A2A 任务（一次 message/send 生成一个 task，可被 tasks/get 查询、tasks/cancel 取消）。
 *
 * @author devon
 */
@Data
@Builder
public class A2aTask {

    private String id;
    private String contextId;
    private A2aTaskState state;
    private String statusMessage;
    @Builder.Default
    private List<A2aPart> artifacts = List.of();
    private Instant createdAt;
    private Instant updatedAt;
    private Map<String, Object> metadata;
}
