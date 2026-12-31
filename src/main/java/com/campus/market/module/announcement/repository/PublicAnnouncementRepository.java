package com.campus.market.module.announcement.repository;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import com.campus.market.common.page.*;
import com.campus.market.module.announcement.dto.PublicAnnouncement;

@Repository
public class PublicAnnouncementRepository {
    private static final String VISIBLE = " FROM announcements WHERE status = 'PUBLISHED' AND published_at <= CURRENT_TIMESTAMP ";
    private final JdbcTemplate jdbc;
    public PublicAnnouncementRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    public List<PublicAnnouncement> recent() {
        return jdbc.query("SELECT id, title, published_at" + VISIBLE
                + "ORDER BY published_at DESC, id DESC LIMIT 3", (rs, row) -> new PublicAnnouncement(
                        rs.getLong("id"), rs.getString("title"), "",
                        rs.getTimestamp("published_at").toLocalDateTime().atOffset(ZoneOffset.ofHours(8))));
    }
    /** 进站弹窗：最新一条已发布且已到发布时间的公告，没有则空。 */
    public Optional<PublicAnnouncement> latest() {
        return jdbc.query("SELECT id, title, content, published_at" + VISIBLE
                + "ORDER BY published_at DESC, id DESC LIMIT 1", (rs, row) -> new PublicAnnouncement(
                        rs.getLong("id"), rs.getString("title"), rs.getString("content"),
                        rs.getTimestamp("published_at").toLocalDateTime().atOffset(ZoneOffset.ofHours(8))))
                .stream().findFirst();
    }
    public PageResult<PublicAnnouncement> list(PageRequest page) {
        long total = jdbc.queryForObject("SELECT COUNT(*)" + VISIBLE, Long.class);
        List<PublicAnnouncement> items = jdbc.query("SELECT id, title, content, published_at" + VISIBLE
                + "ORDER BY published_at DESC, id DESC LIMIT ? OFFSET ?", (rs, row) -> new PublicAnnouncement(
                        rs.getLong("id"), rs.getString("title"), rs.getString("content"),
                        rs.getTimestamp("published_at").toLocalDateTime().atOffset(ZoneOffset.ofHours(8))), page.size(), page.offset());
        return PageResult.of(items, total, page);
    }
    public Optional<PublicAnnouncement> findVisible(long id) {
        return jdbc.query("SELECT id, title, content, published_at" + VISIBLE + "AND id = ?", (rs, row) -> new PublicAnnouncement(
                rs.getLong("id"), rs.getString("title"), rs.getString("content"),
                rs.getTimestamp("published_at").toLocalDateTime().atOffset(ZoneOffset.ofHours(8))), id).stream().findFirst();
    }

    public boolean isDismissed(long userId, long announcementId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM announcement_dismissals WHERE user_id = ? AND announcement_id = ?)
                """, Boolean.class, userId, announcementId));
    }

    public int dismissVisible(long userId, long announcementId) {
        return jdbc.update("INSERT INTO announcement_dismissals (user_id, announcement_id) SELECT ?, id"
                + VISIBLE + "AND id = ?", userId, announcementId);
    }
}
