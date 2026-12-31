package com.campus.market.module.favorite.repository;

import java.time.ZoneOffset;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.exception.BusinessException;
import com.campus.market.common.page.*;
import com.campus.market.module.catalog.dto.PublicImage;
import com.campus.market.module.favorite.dto.OwnFavorite;

@Repository
public class FavoriteRepository {
    private final JdbcTemplate jdbc;
    public FavoriteRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    public boolean contains(long userId, long productId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM favorites WHERE user_id=? AND product_id=?", Long.class, userId, productId) > 0;
    }
    public void lockVisible(long productId) {
        var visible = jdbc.query("SELECT audit_status,trade_status,deleted_at FROM products WHERE id=? FOR UPDATE",
                (rs,n) -> "APPROVED".equals(rs.getString(1)) && "ON_SALE".equals(rs.getString(2)) && rs.getTimestamp(3)==null, productId);
        if (visible.isEmpty() || !visible.getFirst()) throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    public void add(long userId, long productId) {
        // The product row lock serializes duplicate inserts, including different HTTP sessions.
        // Locking read also sees a previous contender's commit under MySQL REPEATABLE READ.
        if (jdbc.query("SELECT id FROM favorites WHERE user_id=? AND product_id=? FOR UPDATE",
                (rs,n)->rs.getLong(1),userId,productId).isEmpty()) {
            jdbc.update("INSERT INTO favorites(user_id,product_id) VALUES(?,?)",userId,productId);
        }
    }
    public void remove(long userId, long productId) {
        jdbc.update("DELETE FROM favorites WHERE user_id=? AND product_id=?", userId, productId);
    }
    public PageResult<OwnFavorite> mine(long userId, PageRequest page) {
        long total = jdbc.queryForObject("SELECT COUNT(*) FROM favorites WHERE user_id=?", Long.class, userId);
        var items = jdbc.query("""
            SELECT f.id,f.product_id,f.created_at,
              CASE WHEN p.deleted_at IS NULL AND p.audit_status='APPROVED' AND p.trade_status='ON_SALE' THEN TRUE ELSE FALSE END available,
              CASE WHEN p.deleted_at IS NULL AND p.audit_status='APPROVED' AND p.trade_status='ON_SALE' THEN p.title ELSE NULL END title,
              CASE WHEN p.deleted_at IS NULL AND p.audit_status='APPROVED' AND p.trade_status='ON_SALE' THEN p.image_path ELSE NULL END image_path,
              CASE WHEN p.deleted_at IS NULL AND p.audit_status='APPROVED' AND p.trade_status='ON_SALE' THEN p.price ELSE NULL END price
            FROM favorites f LEFT JOIN products p ON p.id=f.product_id
            WHERE f.user_id=? ORDER BY f.created_at DESC,f.id DESC LIMIT ? OFFSET ?
            """, (rs,n) -> new OwnFavorite(rs.getLong("id"),rs.getLong("product_id"),rs.getBoolean("available"),
                rs.getBoolean("available") ? null : "商品暂不可查看",
                rs.getString("title"),rs.getBoolean("available") ? PublicImage.safeUrl(rs.getString("image_path")) : null,
                rs.getBigDecimal("price"),rs.getTimestamp("created_at").toLocalDateTime().atOffset(ZoneOffset.ofHours(8))),
                userId,page.size(),page.offset());
        return PageResult.of(items,total,page);
    }
}
