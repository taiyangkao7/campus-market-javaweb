package com.campus.market.common.status;

public enum ProductTradeStatus {
    ON_SALE("在售"),
    ORDERED("已下单"),
    SOLD("已售出"),
    OFF_SHELF("下架");

    private final String label;

    ProductTradeStatus(String label) { this.label = label; }

    public String label() { return label; }
}

