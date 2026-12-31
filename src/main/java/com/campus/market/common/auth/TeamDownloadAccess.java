package com.campus.market.common.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import com.campus.market.common.status.Role;

@Component
public class TeamDownloadAccess {
    private final JdbcTemplate jdbc;
    private final boolean enabled;

    public TeamDownloadAccess(JdbcTemplate jdbc, @Value("${app.team-downloads.enabled:false}") boolean enabled) {
        this.jdbc = jdbc;
        this.enabled = enabled;
    }

    public boolean allows(SessionUser user) {
        if (!enabled || user == null || user.role() != Role.ADMIN) { return false; }
        // Use the immutable login account in the DB, never a nickname or request parameter.
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM users WHERE id = ? AND enabled = TRUE AND role = 'ADMIN'
                AND credential_version = ? AND account IN ('taiyangkao', 'ladao', 'yangguoshi')
                """, Integer.class, user.id(), user.credentialVersion()) == 1;
    }
}
