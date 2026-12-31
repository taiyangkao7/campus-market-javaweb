package com.campus.market.common.status;

public enum WantedStatus {
    OPEN("求购中"),
    RESOLVED("已解决"),
    CLOSED("已关闭");

    private final String label;

    WantedStatus(String label) { this.label = label; }

    public String label() { return label; }
}

