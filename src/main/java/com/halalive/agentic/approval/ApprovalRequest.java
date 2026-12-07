/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.approval;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * 一次人工审批请求：谁、要做什么、为什么需要人看。
 *
 * <p>框架只负责「发起 + 等待 + 拿结论」，谁来看（后台页面、企业微信、Slack）、
 * 看多久（超时）、批准后落地什么，都由业务决定。</p>
 *
 * @param id        审批 id（业务侧回调时用）
 * @param agentId   发起方智能体
 * @param action    动作（工具名 / 步骤名，业务自定义粒度）
 * @param payload   待审内容（报价单、邮件正文、要改的价格…）
 * @param reason    为什么需要审批（业务给的人话）
 * @param createdAt 发起时间
 *
 * @author devon
 */
public record ApprovalRequest(String id,
                              String agentId,
                              String action,
                              Map<String, Object> payload,
                              String reason,
                              Instant createdAt) {

    public static ApprovalRequest of(String agentId, String action,
                                     Map<String, Object> payload, String reason) {
        return new ApprovalRequest(UUID.randomUUID().toString(), agentId, action,
                payload == null ? Map.of() : Map.copyOf(payload), reason, Instant.now());
    }
}
