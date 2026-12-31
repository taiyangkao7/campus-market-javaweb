package com.campus.market.module.report.repository;

import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.exception.BusinessException;

/** 举报落库与后台受理查询（对象可以是商品或商品留言）。业务校验在 service 层。 */
@Repository
public class ProductReportRepository {
    private final JdbcTemplate jdbc;

    public ProductReportRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    /** 后台受理行：targetLabel 对商品是标题，对留言是留言摘要。 */
    public record AdminRow(long id, String reporter, String targetType, String targetLabel,
                           long productId, long messageId, String reason, String category, String status,
                           String handler, Timestamp handledAt, String handleNote, Timestamp createdAt) { }

    private static final String SELECT = "SELECT r.id, r.product_id, r.message_id, r.target_type, r.reason,"
            + " r.category, r.status, r.handled_at, r.handle_note, r.created_at,"
            + " u.nickname AS reporter, h.nickname AS handler,"
            + " p.title AS product_title, m.content AS message_content"
            + " FROM product_reports r"
            + " JOIN users u ON u.id = r.reporter_id"
            + " LEFT JOIN users h ON h.id = r.handler_id"
            + " LEFT JOIN products p ON p.id = r.product_id"
            + " LEFT JOIN product_messages m ON m.id = r.message_id";

    private static AdminRow map(java.sql.ResultSet rs, int index) throws java.sql.SQLException {
        String messageContent = rs.getString("message_content");
        String label = messageContent != null
                ? "留言：" + (messageContent.length() > 40 ? messageContent.substring(0, 40) + "…" : messageContent)
                : rs.getString("product_title");
        return new AdminRow(rs.getLong("id"), rs.getString("reporter"), rs.getString("target_type"), label,
                rs.getLong("product_id"), rs.getLong("message_id"), rs.getString("reason"),
                rs.getString("category"), rs.getString("status"), rs.getString("handler"),
                rs.getTimestamp("handled_at"), rs.getString("handle_note"), rs.getTimestamp("created_at"));
    }

    /** 只有已通过审核且未逻辑删除的商品可以被举报。 */
    public boolean productReportable(long productId) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM products"
                + " WHERE id = ? AND deleted_at IS NULL AND audit_status = 'APPROVED'", Integer.class, productId);
        return count != null && count > 0;
    }

    /** 只有未隐藏的留言可以被举报。 */
    /** 管理员证据视图：即使父商品已删除/下架，也返回留言原文与作者。 */
    public record MessageEvidence(long id, long productId, String productTitle, String productState,
                                  String author, String content, boolean hidden, Timestamp createdAt) { }

    public Optional<MessageEvidence> messageEvidence(long messageId) {
        return jdbc.query("SELECT m.id, m.product_id, m.content, m.hidden, m.created_at,"
                + " u.nickname AS author, p.title AS product_title, p.deleted_at, p.audit_status, p.trade_status"
                + " FROM product_messages m JOIN users u ON u.id = m.author_id"
                + " LEFT JOIN products p ON p.id = m.product_id WHERE m.id = ?",
                (rs, n) -> new MessageEvidence(rs.getLong("id"), rs.getLong("product_id"),
                        rs.getString("product_title"), productState(rs), rs.getString("author"),
                        rs.getString("content"), rs.getBoolean("hidden"), rs.getTimestamp("created_at")),
                messageId).stream().findFirst();
    }

    private static String productState(java.sql.ResultSet rs) throws java.sql.SQLException {
        if (rs.getTimestamp("deleted_at") != null) { return "已删除"; }
        String audit = rs.getString("audit_status");
        if ("REJECTED".equals(audit)) { return "审核驳回"; }
        if ("PENDING".equals(audit)) { return "待审核"; }
        if ("BLOCKED".equals(audit)) { return "已下架"; }
        String trade = rs.getString("trade_status");
        if ("SOLD".equals(trade)) { return "已售出"; }
        if ("OFF_SHELF".equals(trade)) { return "已下架"; }
        return "在售";
    }

    public boolean messageReportable(long messageId) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM product_messages"
                + " WHERE id = ? AND hidden = FALSE", Integer.class, messageId);
        return count != null && count > 0;
    }

    /** 留言所属商品：用于举报成功后跳回商品详情。 */
    public Optional<Long> messageProduct(long messageId) {
        return jdbc.query("SELECT product_id FROM product_messages WHERE id = ?",
                (rs, n) -> rs.getLong(1), messageId).stream().findFirst();
    }

    public boolean hasPending(long reporterId, String targetType, Long productId, Long messageId) {
        Integer count = "MESSAGE".equals(targetType)
                ? jdbc.queryForObject("SELECT COUNT(*) FROM product_reports WHERE reporter_id = ?"
                        + " AND target_type = 'MESSAGE' AND message_id = ? AND status = 'PENDING'",
                        Integer.class, reporterId, messageId)
                : jdbc.queryForObject("SELECT COUNT(*) FROM product_reports WHERE reporter_id = ?"
                        + " AND target_type = 'PRODUCT' AND product_id = ? AND status = 'PENDING'",
                        Integer.class, reporterId, productId);
        return count != null && count > 0;
    }

    /** 公开红标：只看商品举报，取未被驳回的最高优先级类别（危险 > 伪劣 > 淫秽）。 */
    public Optional<String> openCategory(long productId) {
        return jdbc.query("SELECT category FROM product_reports"
                + " WHERE product_id = ? AND target_type = 'PRODUCT' AND status IN ('PENDING','PROCESSED')"
                + " ORDER BY CASE category WHEN 'DANGEROUS' THEN 0 WHEN 'QUALITY' THEN 1 ELSE 2 END, id"
                + " LIMIT 1", (rs, n) -> rs.getString(1), productId).stream().findFirst();
    }

    /** 批量取列表页角标：商品 id → 最高优先级类别（危险 > 伪劣 > 淫秽）。 */
    public java.util.Map<Long, String> openCategories(java.util.List<Long> productIds) {
        if (productIds == null || productIds.isEmpty()) { return java.util.Map.of(); }
        String placeholders = String.join(",", java.util.Collections.nCopies(productIds.size(), "?"));
        java.util.Map<Long, String> result = new java.util.HashMap<>();
        jdbc.query("SELECT product_id, category FROM product_reports"
                + " WHERE target_type = 'PRODUCT' AND status IN ('PENDING','PROCESSED')"
                + " AND product_id IN (" + placeholders + ")"
                + " ORDER BY CASE category WHEN 'DANGEROUS' THEN 0 WHEN 'QUALITY' THEN 1 ELSE 2 END, id",
                rs -> { result.putIfAbsent(rs.getLong(1), rs.getString(2)); },
                productIds.toArray());
        return result;
    }

    public long insert(long reporterId, String targetType, Long productId, Long messageId,
                       String reason, String category) {
        GeneratedKeyHolder holder = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO product_reports (reporter_id, target_type, product_id, message_id, reason, category)"
                            + " VALUES (?, ?, ?, ?, ?, ?)", new String[] {"id"});
            statement.setLong(1, reporterId);
            statement.setString(2, targetType);
            if (productId == null) { statement.setNull(3, java.sql.Types.BIGINT); } else { statement.setLong(3, productId); }
            if (messageId == null) { statement.setNull(4, java.sql.Types.BIGINT); } else { statement.setLong(4, messageId); }
            statement.setString(5, reason);
            statement.setString(6, category);
            return statement;
        }, holder);
        Number key = holder.getKey();
        if (key == null) { throw new BusinessException(ErrorCode.SYSTEM_ERROR); }
        return key.longValue();
    }

    public List<AdminRow> list(String status) {
        return status == null
                ? jdbc.query(SELECT + " ORDER BY r.status = 'PENDING' DESC, r.created_at DESC, r.id DESC LIMIT 200", ProductReportRepository::map)
                : jdbc.query(SELECT + " WHERE r.status = ? ORDER BY r.created_at DESC, r.id DESC LIMIT 200",
                        ProductReportRepository::map, status);
    }

    public Optional<AdminRow> find(long id) {
        return jdbc.query(SELECT + " WHERE r.id = ?", ProductReportRepository::map, id).stream().findFirst();
    }

    /** 受理：只接受仍处于 PENDING 的举报，返回受影响行数。 */
    public int handle(long id, String status, long handlerId, String note) {
        return jdbc.update("UPDATE product_reports SET status = ?, handler_id = ?,"
                + " handled_at = CURRENT_TIMESTAMP, handle_note = ? WHERE id = ? AND status = 'PENDING'",
                status, handlerId, note, id);
    }
}
