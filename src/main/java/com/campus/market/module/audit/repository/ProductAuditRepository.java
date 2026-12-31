package com.campus.market.module.audit.repository;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import com.campus.market.common.page.PageRequest;
import com.campus.market.common.page.PageResult;
import com.campus.market.common.status.AuditStatus;

/** 商品审核队列：读 products 表，写审核结论与留痕。 */
@Repository
public class ProductAuditRepository {
    private final JdbcTemplate jdbc;

    public ProductAuditRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public record Row(long id, String title, String sellerNickname, BigDecimal price,
                      AuditStatus auditStatus, String submittedDate) { }

    public PageResult<Row> page(AuditStatus status, PageRequest request) {
        String where = " WHERE p.deleted_at IS NULL" + (status == null ? "" : " AND p.audit_status = ?");
        Object[] filter = status == null ? new Object[0] : new Object[] { status.name() };
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM products p" + where, Long.class, filter);
        List<Object> pageArgs = new ArrayList<>(Arrays.asList(filter));
        pageArgs.add(request.size());
        pageArgs.add(request.offset());
        String sql = "SELECT p.id, p.title, u.nickname AS seller, p.price, p.audit_status, p.published_at "
                + "FROM products p JOIN users u ON u.id = p.seller_id" + where
                + " ORDER BY p.published_at ASC, p.id ASC LIMIT ? OFFSET ?";
        List<Row> items = jdbc.query(sql,
                (rs, n) -> new Row(rs.getLong("id"), rs.getString("title"), rs.getString("seller"),
                        rs.getBigDecimal("price"), AuditStatus.valueOf(rs.getString("audit_status")),
                        rs.getTimestamp("published_at") == null ? ""
                                : rs.getTimestamp("published_at").toLocalDateTime().toLocalDate().toString().replace('-', '.')),
                pageArgs.toArray());
        return PageResult.of(items, total == null ? 0 : total, request);
    }

    public Optional<AuditStatus> statusOf(long productId) {
        return jdbc.query("SELECT audit_status FROM products WHERE id = ?",
                (rs, n) -> AuditStatus.valueOf(rs.getString("audit_status")), productId).stream().findFirst();
    }

    /**
     * 只贴审核贴纸：写 audit_status 与留痕，不改 trade_status。
     * 交易状态属交易模块，审核通过与否由前台查询按 audit_status 过滤。
     * WHERE 带 audit_status = 'PENDING' 前置：并发下「通过」与「驳回」只有先提交的一方
     * 更新到行（返回 1），后到方返回 0，由服务层抛 STATE_CONFLICT（组长验收 #3）。
     */
    public int decide(long productId, AuditStatus status, long auditorId, String note) {
        String sql = "UPDATE products SET audit_status = ?, audited_by = ?, audited_at = CURRENT_TIMESTAMP, "
                + "audit_note = ? WHERE id = ? AND audit_status = 'PENDING' AND deleted_at IS NULL";
        return jdbc.update(sql, status.name(), auditorId, note, productId);
    }

    /** 管理员审核详情行：不带可见性过滤，PENDING/REJECTED/BLOCKED 都能看。 */
    public record DetailRow(long id, String title, String categoryName, String areaName, BigDecimal price,
                            String conditionText, String description, String imageUrl, String courseName,
                            String major, String edition, String isbn, long sellerId, String sellerNickname,
                            AuditStatus auditStatus, String auditNote, String submittedDate) { }

    /** 管理员专用详情查询：公开详情页会过滤待审商品（404），审核员需要能看描述与图片（组长验收 #2）。 */
    public Optional<DetailRow> findAny(long productId) {
        return jdbc.query("SELECT p.id, p.title, c.name AS category_name, a.name AS area_name, p.price, "
                + "p.condition_text, p.description, p.image_path, p.course_name, p.major, p.edition, p.isbn, "
                + "p.seller_id, u.nickname AS seller, p.audit_status, p.audit_note, p.published_at "
                + "FROM products p JOIN categories c ON c.id = p.category_id "
                + "JOIN meeting_areas a ON a.id = p.area_id JOIN users u ON u.id = p.seller_id WHERE p.id = ?",
                (rs, n) -> new DetailRow(rs.getLong("id"), rs.getString("title"), rs.getString("category_name"),
                        rs.getString("area_name"), rs.getBigDecimal("price"), rs.getString("condition_text"),
                        rs.getString("description"), safeImage(rs.getString("image_path")), rs.getString("course_name"),
                        rs.getString("major"), rs.getString("edition"), rs.getString("isbn"), rs.getLong("seller_id"), rs.getString("seller"),
                        AuditStatus.valueOf(rs.getString("audit_status")), rs.getString("audit_note"),
                        rs.getTimestamp("published_at") == null ? ""
                                : rs.getTimestamp("published_at").toLocalDateTime().toLocalDate().toString().replace('-', '.')),
                productId).stream().findFirst();
    }

    /** 与 catalog.PublicImage 相同的白名单规则：只接受站内图片路径，其余回退占位图。 */
    private static String safeImage(String path) {
        if (path != null && path.matches("/(images/[A-Za-z0-9_/-]+\\.(?i:png|jpe?g|webp|gif|svg)|uploads/[A-Za-z0-9_/-]+\\.(?i:png|jpe?g|webp|gif))")
                && !path.contains("//")) return path;
        return "/images/product-placeholder.svg";
    }
}

