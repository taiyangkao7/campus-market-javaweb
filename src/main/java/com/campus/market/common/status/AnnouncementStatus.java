package com.campus.market.common.status;

public enum AnnouncementStatus {
    DRAFT("草稿"),
    PUBLISHED("已发布");

    private final String label;

    AnnouncementStatus(String label) { this.label = label; }

    public String label() { return label; }
}

