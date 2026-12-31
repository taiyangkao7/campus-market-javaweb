package com.campus.market.module.user.repository;

import java.util.Optional;
import java.time.ZoneId;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import com.campus.market.common.status.Role;
import com.campus.market.module.user.dto.OwnProfile;

@Repository
public class UserAccountRepository {
    private final JdbcTemplate jdbc;
    public UserAccountRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    /** 内部认证记录，禁止作为页面模型或接口返回。 */
    public record Credentials(long id, String passwordHash, String nickname, Role role, boolean enabled, long credentialVersion) {}

    public boolean accountExists(String account) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE account = ?", Long.class, account) > 0;
    }

    public void create(String account, String hash, String nickname, String contact) {
        jdbc.update("INSERT INTO users (account, password_hash, nickname, contact, role, enabled) VALUES (?, ?, ?, ?, 'USER', TRUE)",
                account, hash, nickname, contact);
    }

    public Optional<Credentials> credentials(String account) {
        return jdbc.query("SELECT id, password_hash, nickname, role, enabled, credential_version FROM users WHERE account = ?",
                (rs, row) -> new Credentials(rs.getLong("id"), rs.getString("password_hash"),
                        rs.getString("nickname"), Role.valueOf(rs.getString("role")), rs.getBoolean("enabled"),rs.getLong("credential_version")),
                account).stream().findFirst();
    }

    public Optional<OwnProfile> enabledProfile(long id) {
        return jdbc.query("SELECT id, account, nickname, contact, created_at FROM users WHERE id = ? AND enabled = TRUE",
                (rs, row) -> new OwnProfile(rs.getLong("id"), rs.getString("account"),
                        rs.getString("nickname"), rs.getString("contact"),
                        rs.getTimestamp("created_at").toInstant().atZone(ZoneId.of("Asia/Shanghai")).toOffsetDateTime()),
                id).stream().findFirst();
    }

    public int updateOwnProfile(long id, String nickname, String contact) {
        return jdbc.update("UPDATE users SET nickname = ?, contact = ?, updated_at = CURRENT_TIMESTAMP WHERE id = ? AND enabled = TRUE",
                nickname, contact, id);
    }
}
