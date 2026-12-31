package com.campus.market.module.trade.repository;

import static com.campus.market.module.report.repository.ProductReportRepository.HIDES_PRODUCT;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.List;
import com.campus.market.common.auth.SessionUser;
import com.campus.market.common.status.Role;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import com.campus.market.common.status.AuditStatus;
import com.campus.market.common.status.OrderStatus;
import com.campus.market.common.status.ProductTradeStatus;

@Repository
public class TradeRepository {

    private final JdbcTemplate jdbc;

    public TradeRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record Product(
        long id,
        long sellerId,
        String title,
        BigDecimal price,
        AuditStatus auditStatus,
        ProductTradeStatus tradeStatus,
        Long currentOrderId,
        boolean deleted) {
    }

    public boolean hasHidingReportForUpdate(long productId) {
        return !jdbc.query("SELECT r.id FROM product_reports r WHERE r.product_id = ? AND "
                        + HIDES_PRODUCT + " LIMIT 1 FOR UPDATE",
                (rs, row) -> rs.getLong(1), productId).isEmpty();
    }

    public Optional<Product> lockProduct(long productId) {
        return jdbc.query("""
                SELECT id, seller_id, title, price,
                       audit_status, trade_status, current_order_id, deleted_at
                FROM products
                WHERE id = ?
                FOR UPDATE
                """, (rs, row) -> new Product(
            rs.getLong("id"),
            rs.getLong("seller_id"),
            rs.getString("title"),
            rs.getBigDecimal("price"),
            AuditStatus.valueOf(rs.getString("audit_status")),
            ProductTradeStatus.valueOf(rs.getString("trade_status")),
            rs.getObject("current_order_id", Long.class),
            rs.getTimestamp("deleted_at") != null
        ), productId).stream().findFirst();
    }

    /** Current reads under MySQL REPEATABLE READ; locks last until this order transaction ends. */
    public List<SessionUser> lockEnabledParticipants(long buyerId,long sellerId) {
        return jdbc.query("""
            SELECT id,nickname,role,credential_version FROM users
            WHERE id IN (?,?) AND enabled=TRUE
            ORDER BY id FOR UPDATE
            """,(rs,row)->new SessionUser(rs.getLong("id"),rs.getString("nickname"),
                Role.valueOf(rs.getString("role")),rs.getLong("credential_version")),Math.min(buyerId,sellerId),Math.max(buyerId,sellerId));
    }

    public int reserveProduct(long productId, long buyerId) {
        return jdbc.update("""
                UPDATE products
                SET trade_status = ?
                WHERE id = ?
                  AND seller_id <> ?
                  AND audit_status = ?
                  AND trade_status = ?
                  AND current_order_id IS NULL
                  AND deleted_at IS NULL
                """,
            ProductTradeStatus.ORDERED.name(),
            productId,
            buyerId,
            AuditStatus.APPROVED.name(),
            ProductTradeStatus.ON_SALE.name());
    }

    public long insertOrder(Product product, long buyerId) {
        var keys = new GeneratedKeyHolder();

        jdbc.update(connection -> {
            var statement = connection.prepareStatement("""
                    INSERT INTO orders (
                        product_id, buyer_id, seller_id,
                        title_snapshot, price_snapshot, status
                    )
                    VALUES (?, ?, ?, ?, ?, ?)
                    """, new String[]{"id"});

            statement.setLong(1, product.id());
            statement.setLong(2, buyerId);
            statement.setLong(3, product.sellerId());
            statement.setString(4, product.title());
            statement.setBigDecimal(5, product.price());
            statement.setString(6, OrderStatus.PENDING_CONFIRMATION.name());
            return statement;
        }, keys);

        Number id = keys.getKey();
        if (id == null) {
            throw new IllegalStateException("订单编号未生成");
        }
        return id.longValue();
    }

    public int linkOrder(long productId, long orderId) {
        return jdbc.update("""
                UPDATE products
                SET current_order_id = ?
                WHERE id = ?
                  AND audit_status = ?
                  AND trade_status = ?
                  AND current_order_id IS NULL
                  AND deleted_at IS NULL
                """,
            orderId,
            productId,
            AuditStatus.APPROVED.name(),
            ProductTradeStatus.ORDERED.name());
    }

    public int appendCreationLog(long orderId, long buyerId) {
        return jdbc.update("""
                INSERT INTO order_action_logs (
                    order_id, actor_id, action,
                    from_status, to_status
                )
                VALUES (?, ?, 'REQUEST_ORDER', NULL, ?)
                """,
            orderId,
            buyerId,
            OrderStatus.PENDING_CONFIRMATION.name());
    }

    public boolean hasActiveOrderForUpdate(long productId) {
        return !jdbc.query("""
            SELECT id FROM orders WHERE product_id=? AND status IN ('PENDING_CONFIRMATION','WAITING_HANDOVER')
            ORDER BY id FOR UPDATE
            """,(rs,n)->rs.getLong(1),productId).isEmpty();
    }

    public int releaseOrder(long productId,long orderId) {
        return jdbc.update("""
            UPDATE products SET trade_status='ON_SALE',current_order_id=NULL,updated_at=CURRENT_TIMESTAMP(6)
            WHERE id=? AND current_order_id=? AND trade_status='ORDERED' AND audit_status='APPROVED' AND deleted_at IS NULL
            """,productId,orderId);
    }
    public int unlinkSoldOrder(long productId,long orderId) {
        return jdbc.update("""
            UPDATE products SET current_order_id=NULL,updated_at=CURRENT_TIMESTAMP(6)
            WHERE id=? AND current_order_id=? AND trade_status='SOLD' AND audit_status='APPROVED' AND deleted_at IS NULL
            """,productId,orderId);
    }

    public int offShelf(long productId) {
        return jdbc.update("UPDATE products SET trade_status='OFF_SHELF',updated_at=CURRENT_TIMESTAMP WHERE id=? AND deleted_at IS NULL",productId);
    }
    public int republish(long productId) {
        return jdbc.update("""
            UPDATE products SET trade_status='ON_SALE',audit_status='PENDING',updated_at=CURRENT_TIMESTAMP
            WHERE id=? AND deleted_at IS NULL
            """,productId);
    }
    public int deleteProduct(long productId) {
        return jdbc.update("""
            UPDATE products SET deleted_at=CURRENT_TIMESTAMP,updated_at=CURRENT_TIMESTAMP,
                trade_status=CASE WHEN trade_status='SOLD' THEN 'SOLD' ELSE 'OFF_SHELF' END
            WHERE id=? AND deleted_at IS NULL
            """,productId);
    }
}
