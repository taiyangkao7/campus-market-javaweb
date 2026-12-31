package com.campus.market.module.user.repository;

import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import com.campus.market.common.auth.SessionUser;
import com.campus.market.common.status.Role;

@Repository
public class UserIdentityRepository {
    private final JdbcTemplate jdbc;

    public UserIdentityRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public Optional<SessionUser> findEnabled(long id) {
        return jdbc.query("SELECT id, nickname, role, credential_version FROM users WHERE id = ? AND enabled = TRUE",
                (rs, row) -> new SessionUser(rs.getLong("id"), rs.getString("nickname"),
                        Role.valueOf(rs.getString("role")),rs.getLong("credential_version")), id).stream().findFirst();
    }
}
