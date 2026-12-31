package com.campus.market.common.status;

public enum OrderStatus {
    PENDING_CONFIRMATION("待卖家确认"),
    WAITING_HANDOVER("待交接"),
    COMPLETED("已完成"),
    CANCELLED("已取消"),
    REJECTED("已拒绝"),
    ADMIN_CLOSED("管理关闭");

    private final String label;

    OrderStatus(String label) { this.label = label; }

    public String label() { return label; }
}

