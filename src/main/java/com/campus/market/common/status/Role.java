package com.campus.market.common.status;

public enum Role {
    USER("普通用户"),
    ADMIN("管理员");

    private final String label;

    Role(String label) { this.label = label; }

    public String label() { return label; }
}

