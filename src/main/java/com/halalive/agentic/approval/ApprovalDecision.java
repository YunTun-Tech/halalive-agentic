/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.approval;

/**
 * 审批结论。
 *
 * @author devon
 */
public enum ApprovalDecision {
    /** 通过：继续执行。 */
    APPROVED,
    /** 驳回：不执行，并说明原因。 */
    REJECTED,
    /** 超时未处理：按未通过处理，但不视为人工反对。 */
    EXPIRED
}
