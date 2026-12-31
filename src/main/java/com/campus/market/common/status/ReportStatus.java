package com.campus.market.common.status;

public enum ReportStatus {
    PENDING("待处理"),
    PROCESSED("已处理"),
    DISMISSED("不予处理");

    private final String label;

    ReportStatus(String label) { this.label = label; }

    public String label() { return label; }
}

