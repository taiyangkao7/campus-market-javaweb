package com.campus.market.module.user.dto;

import java.util.Arrays;

/** 本人业务入口。待组员模块接入时替换各页内容，不伪造业务记录或统计。 */
public enum MemberSection {
    PRODUCTS("products", "我的商品", "查看与管理自己发布的校园好物", "icon-bag"),
    FAVORITES("favorites", "我的收藏", "留住心仪好物，方便下次再找", "icon-heart"),
    WANTED("wanted", "我的求购", "查看自己发布的需求与处理进展", "icon-note"),
    ORDERS("orders", "我的订单", "查看自己参与的买卖及交接记录", "icon-book"),
    REVIEWS("reviews", "我的评价", "查看与本人交易相关的评价", "icon-shield");

    private final String slug;
    private final String title;
    private final String description;
    private final String icon;
    MemberSection(String slug, String title, String description, String icon) {
        this.slug = slug; this.title = title; this.description = description; this.icon = icon;
    }
    public String getSlug() { return slug; }
    public String getTitle() { return title; }
    public String getDescription() { return description; }
    public String getIcon() { return icon; }
    public String getPath() { return "/user/" + slug; }
    public static MemberSection fromPath(String path) {
        return Arrays.stream(values()).filter(section -> section.getPath().equals(path)).findFirst().orElseThrow();
    }
}
