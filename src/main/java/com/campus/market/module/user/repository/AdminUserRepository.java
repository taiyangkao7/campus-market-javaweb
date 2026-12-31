package com.campus.market.module.user.repository;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import com.campus.market.common.page.PageRequest;
import com.campus.market.common.page.PageResult;
import com.campus.market.common.status.Role;

/** 后台用户管理：只读账号列表与启停，不触碰密码哈希与找回凭据。 */
@Repository
public class AdminUserRepository {
    private final JdbcTemplate jdbc;

    public AdminUserRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public record Row(long id, String account, String nickname, Role role, boolean enabled, String createdDate) { }

    private static final String COLUMNS = "id, account, nickname, role, enabled, created_at";

    private static Row map(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new Row(rs.getLong("id"), rs.getString("account"), rs.getString("nickname"),
                Role.valueOf(rs.getString("role")), rs.getBoolean("enabled"),
                rs.getTimestamp("created_at") == null ? ""
                        : rs.getTimestamp("created_at").toLocalDateTime().toLocalDate().toString().replace('-', '.'));
    }

    public PageResult<Row> page(String keyword, Role role, Boolean enabled, PageRequest request) {
        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        List<Object> args = new ArrayList<>();
        if (keyword != null && !keyword.isBlank()) {
            where.append(" AND (account LIKE ? OR nickname LIKE ?)");
            String like = "%" + keyword.strip() + "%";
            args.add(like);
            args.add(like);
        }
        if (role != null) { where.append(" AND role = ?"); args.add(role.name()); }
        if (enabled != null) { where.append(" AND enabled = ?"); args.add(enabled); }

        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM users" + where, Long.class, args.toArray());
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(request.size());
        pageArgs.add(request.offset());
        List<Row> items = jdbc.query("SELECT " + COLUMNS + " FROM users" + where
                + " ORDER BY id DESC LIMIT ? OFFSET ?", AdminUserRepository::map, pageArgs.toArray());
        return PageResult.of(items, total == null ? 0 : total, request);
    }

    public Optional<Row> findById(long id) {
        return jdbc.query("SELECT " + COLUMNS + " FROM users WHERE id = ?", AdminUserRepository::map, id)
                .stream().findFirst();
    }

    public int setEnabled(long id, boolean enabled) {
        return jdbc.update("UPDATE users SET enabled = ?, updated_at = CURRENT_TIMESTAMP WHERE id = ?", enabled, id);
    }

    /** 停用后旧会话凭 credential_version 判定失效；这里同时推进版本号，确保已被踢下线。 */
    public int disableAndRevoke(long id) {
        return jdbc.update("UPDATE users SET enabled = FALSE, credential_version = credential_version + 1, "
                + "updated_at = CURRENT_TIMESTAMP WHERE id = ?", id);
    }

    public long countEnabledAdmins() {
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE role = 'ADMIN' AND enabled = TRUE", Long.class);
        return count == null ? 0 : count;
    }

    /** 事务内锁定全部启用中的管理员行并返回数量。
     *  必须逐行 SELECT ... FOR UPDATE（不能用聚合）：聚合查询没有可锁定的行，
     *  并发互停时不会真正互斥。锁住实际行后，第二个事务会阻塞到第一个提交，
     *  随后重新计数——避免「最后两名管理员互停清零」（组长验收 #1）。 */
    public long countEnabledAdminsForUpdate() {
        List<Long> ids = jdbc.queryForList(
                "SELECT id FROM users WHERE role = 'ADMIN' AND enabled = TRUE FOR UPDATE", Long.class);
        return ids.size();
    }
}
