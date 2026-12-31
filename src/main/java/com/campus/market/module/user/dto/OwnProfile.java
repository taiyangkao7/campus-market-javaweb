package com.campus.market.module.user.dto;

import java.time.OffsetDateTime;

/** 仅用于已认证用户的本人资料页面 / 接口；不得复用于公开列表。 */
public record OwnProfile(long id, String account, String nickname, String contact, OffsetDateTime createdAt) {
    public String initial() {
        return nickname == null || nickname.isEmpty() ? "同" : new String(Character.toChars(nickname.codePointAt(0)));
    }
}
