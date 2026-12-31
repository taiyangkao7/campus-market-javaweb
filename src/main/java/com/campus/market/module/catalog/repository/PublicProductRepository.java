package com.campus.market.module.catalog.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import com.campus.market.common.page.PageResult;
import com.campus.market.module.catalog.dto.*;
import static com.campus.market.module.report.repository.ProductReportRepository.HIDES_PRODUCT;

@Repository
public class PublicProductRepository {
    /** Public product predicate for queries using the products alias p. */
    public static final String VISIBLE = " p.deleted_at IS NULL AND p.audit_status = 'APPROVED' AND p.trade_status = 'ON_SALE'"
            + " AND NOT EXISTS (SELECT 1 FROM product_reports r WHERE r.product_id = p.id AND " + HIDES_PRODUCT + ") ";
    private static final String FROM = """
        FROM products p
        JOIN categories c ON c.id = p.category_id
        JOIN meeting_areas a ON a.id = p.area_id
        JOIN users u ON u.id = p.seller_id
        """;
    private static final String SELECT = """
        SELECT p.id, p.title, p.category_id, c.name AS category_name,
               p.area_id, a.name AS area_name, p.price, p.condition_text, p.description,
               p.image_path, p.course_name, p.major, p.edition, p.isbn,p.building_number,
               u.nickname AS seller_nickname, p.published_at,
               (SELECT COUNT(DISTINCT f.user_id) FROM favorites f WHERE f.product_id = p.id) AS favorite_count
        """;
    private final JdbcTemplate jdbc;
    public PublicProductRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public PageResult<PublicProduct> search(ProductSearch query) {
        List<Object> parameters = new ArrayList<>();
        StringBuilder where = new StringBuilder(" WHERE ").append(VISIBLE);
        equal(where, parameters, "p.category_id", query.categoryId());
        equal(where, parameters, "p.area_id", query.areaId());
        if (query.minPrice() != null) { where.append(" AND p.price >= ?"); parameters.add(query.minPrice()); }
        if (query.maxPrice() != null) { where.append(" AND p.price <= ?"); parameters.add(query.maxPrice()); }
        if (query.keyword() != null) {
            where.append(" AND (LOWER(p.title) LIKE LOWER(?) ESCAPE '!' OR LOWER(p.description) LIKE LOWER(?) ESCAPE '!')");
            parameters.add(pattern(query.keyword())); parameters.add(pattern(query.keyword()));
        }
        like(where, parameters, "p.course_name", query.courseName());
        like(where, parameters, "p.major", query.major());
        like(where, parameters, "p.edition", query.edition());
        long total = jdbc.queryForObject("SELECT COUNT(*) FROM products p" + where, Long.class, parameters.toArray());
        // Whitelisted branches; request text never becomes an ORDER BY expression.
        String sort = "popular".equals(query.sort()) ? "favorite_count DESC, " : "";
        var paging = query.paging();
        parameters.add(paging.size()); parameters.add(paging.offset());
        List<PublicProduct> products = jdbc.query(SELECT + FROM + where + " ORDER BY " + sort
                + "p.published_at DESC, p.id DESC LIMIT ? OFFSET ?", this::map, parameters.toArray());
        return PageResult.of(products, total, paging);
    }
    public Optional<PublicProduct> findVisible(long id) {
        return jdbc.query(SELECT + FROM + " WHERE " + VISIBLE + " AND p.id = ?", this::map, id).stream().findFirst();
    }
    public Optional<Long> visibleSellerId(long id) {
        return jdbc.query("SELECT p.seller_id FROM products p WHERE "+VISIBLE+" AND p.id=?",
                (rs,row) -> rs.getLong(1),id).stream().findFirst();
    }
    /** 与公开详情同一套可见性判定：未删除、已通过审核、在售，且没有待处理或成立的商品举报。供其它模块复用，避免各写一份口径。 */
    public boolean isVisible(long id) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM products p WHERE " + VISIBLE + " AND p.id = ?",
                Integer.class, id);
        return count != null && count > 0;
    }
    private PublicProduct map(ResultSet rs, int row) throws SQLException {
        return new PublicProduct(rs.getLong("id"), rs.getString("title"), rs.getLong("category_id"),
                rs.getString("category_name"), rs.getLong("area_id"), rs.getString("area_name"),
                rs.getBigDecimal("price"), rs.getString("condition_text"), rs.getString("description"),
                PublicImage.safeUrl(rs.getString("image_path")), rs.getString("course_name"),
                rs.getString("major"), rs.getString("edition"), rs.getString("isbn"),
                rs.getString("seller_nickname"), rs.getTimestamp("published_at").toLocalDateTime().atOffset(ZoneOffset.ofHours(8)),
                rs.getLong("favorite_count"),rs.getObject("building_number",Integer.class));
    }
    private static void equal(StringBuilder where, List<Object> args, String column, Object value) {
        if (value != null) { where.append(" AND ").append(column).append(" = ?"); args.add(value); }
    }
    private static void like(StringBuilder where, List<Object> args, String column, String value) {
        if (value != null) { where.append(" AND LOWER(").append(column).append(") LIKE LOWER(?) ESCAPE '!'"); args.add(pattern(value)); }
    }
    private static String pattern(String value) { return "%" + value.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%"; }
}
