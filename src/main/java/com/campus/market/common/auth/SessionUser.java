package com.campus.market.common.auth;

import java.io.Serializable;
import com.campus.market.common.status.Role;

// 不放密码、联系方式；用户编号和角色只能由后端从数据库读取。
public record SessionUser(long id, String nickname, Role role,
        @com.fasterxml.jackson.annotation.JsonIgnore long credentialVersion) implements Serializable {
    /** Compatibility for existing module callers; authenticate with the DB version. */
    public SessionUser(long id, String nickname, Role role) { this(id,nickname,role,0); }
}
