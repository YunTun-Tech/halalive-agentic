/*
 * Copyright (c) 2026 HalaLive.
 */

/**
 * 人工审批（HITL）：框架只抽象「发起—等待—结论」，业务决定谁审、审什么。
 *
 * <pre>
 * ApprovalRequest      审批请求：agent / action / payload / reason
 * ApprovalDecision     APPROVED / REJECTED / EXPIRED
 * ApprovalGate         闸门接口（业务实现排队、通知、超时）
 * InMemoryApprovalQueue 单进程队列：挂起 + approve/reject/expire
 * </pre>
 *
 * <p>接入点：工具定义里的 {@code requiresApproval}、Workflow 的审批节点。
 * 具体哪些动作要审（报价、发邮件、改价）由业务配置，框架不写死。</p>
 */
package com.halalive.agentic.approval;
