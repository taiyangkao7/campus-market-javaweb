package com.campus.market.module.announcement.repository;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import com.campus.market.common.page.PageRequest;
import com.campus.market.common.page.PageResult;
import com.campus.market.common.status.AnnouncementStatus;

/** 后台公告管理：含草稿，可发布、撤回、编辑、删除。 */
@Repository
public class AdminAnnouncementRepository {
    private final JdbcTemplate jdbc;

    public AdminAnnouncementRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public record Row(long id, String title, String content, AnnouncementStatus status,
                      LocalDateTime publishedAt, LocalDateTime createdAt) {
        public String publishedDate() {
            return publishedAt == null ? "" : publishedAt.toLocalDate().toString().replace('-', '.');
        }
        public String createdDate() {
            return createdAt == null ? "" : createdAt.toLocalDate().toString().replace('-', '.');
        }
    }

    private static final String COLS = "id, title, content, status, published_at, created_at";

    private static Row map(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new Row(rs.getLong("id"), rs.getString("title"), rs.getString("content"),
                AnnouncementStatus.valueOf(rs.getString("status")),
                rs.getTimestamp("published_at") == null ? null : rs.getTimestamp("published_at").toLocalDateTime(),
                rs.getTimestamp("created_at") == null ? null : rs.getTimestamp("created_at").toLocalDateTime());
    }

    public PageResult<Row> page(AnnouncementStatus status, PageRequest request) {
        List<Object> args = new ArrayList<>();
        String where = "";
        if (status != null) { where = " WHERE status = ?"; args.add(status.name()); }
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM announcements" + where, Long.class, args.toArray());
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(request.size());
        pageArgs.add(request.offset());
        List<Row> items = jdbc.query("SELECT " + COLS + " FROM announcements" + where
                + " ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?", AdminAnnouncementRepository::map, pageArgs.toArray());
        return PageResult.of(items, total == null ? 0 : total, request);
    }

    public Optional<Row> findById(long id) {
        return jdbc.query("SELECT " + COLS + " FROM announcements WHERE id = ?", AdminAnnouncementRepository::map, id)
                .stream().findFirst();
    }

    public long insert(String title, String content) {
        jdbc.update("INSERT INTO announcements (title, content, status) VALUES (?, ?, 'DRAFT')", title, content);
        Long id = jdbc.queryForObject("SELECT MAX(id) FROM announcements", Long.class);
        return id == null ? 0 : id;
    }

    public int update(long id, String title, String content) {
        return jdbc.update("UPDATE announcements SET title = ?, content = ? WHERE id = ?", title, content, id);
    }

    public int publish(long id) {
        return jdbc.update("UPDATE announcements SET status = 'PUBLISHED', published_at = CURRENT_TIMESTAMP WHERE id = ?", id);
    }

    public int unpublish(long id) {
        return jdbc.update("UPDATE announcements SET status = 'DRAFT', published_at = NULL WHERE id = ?", id);
    }

    public int delete(long id) {
        return jdbc.update("DELETE FROM announcements WHERE id = ?", id);
    }
}
