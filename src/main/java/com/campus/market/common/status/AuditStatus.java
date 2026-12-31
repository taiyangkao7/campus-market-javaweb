package com.campus.market.common.status;

public enum AuditStatus {
    PENDING("待审核"),
    APPROVED("通过"),
    REJECTED("驳回"),
    BLOCKED("屏蔽");

    private final String label;

    AuditStatus(String label) { this.label = label; }

    public String label() { return label; }
}

