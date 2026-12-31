package com.campus.market.module.favorite.repository;

import static com.campus.market.module.catalog.repository.PublicProductRepository.VISIBLE;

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
        var visible = jdbc.query("SELECT p.id FROM products p WHERE p.id=? AND " + VISIBLE + " FOR UPDATE",
                (rs, row) -> rs.getLong(1), productId);
        if (visible.isEmpty()) throw new BusinessException(ErrorCode.NOT_FOUND);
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
              CASE WHEN %1$s THEN TRUE ELSE FALSE END available,
              CASE WHEN %1$s THEN p.title ELSE NULL END title,
              CASE WHEN %1$s THEN p.image_path ELSE NULL END image_path,
              CASE WHEN %1$s THEN p.price ELSE NULL END price
            FROM favorites f LEFT JOIN products p ON p.id=f.product_id
            WHERE f.user_id=? ORDER BY f.created_at DESC,f.id DESC LIMIT ? OFFSET ?
            """.formatted(VISIBLE), (rs,n) -> new OwnFavorite(rs.getLong("id"),rs.getLong("product_id"),rs.getBoolean("available"),
                rs.getBoolean("available") ? null : "商品暂不可查看",
                rs.getString("title"),rs.getBoolean("available") ? PublicImage.safeUrl(rs.getString("image_path")) : null,
                rs.getBigDecimal("price"),rs.getTimestamp("created_at").toLocalDateTime().atOffset(ZoneOffset.ofHours(8))),
                userId,page.size(),page.offset());
        return PageResult.of(items,total,page);
    }
}
