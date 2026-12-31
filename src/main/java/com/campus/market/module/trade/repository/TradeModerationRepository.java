package com.campus.market.module.trade.repository;

import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import com.campus.market.common.page.*;
import com.campus.market.common.status.*;

/** B模块的管理处置证据；C后台调用同一事务服务。 */
@Repository
public class TradeModerationRepository {
    private final JdbcTemplate jdbc;
    public TradeModerationRepository(JdbcTemplate jdbc) {this.jdbc=jdbc;}
    public record ProductView(long productId,String title,String auditStatus,String tradeStatus,Long currentOrderId) {}
    public record Entry(long id,String action,long actorId,String reason,OffsetDateTime createdAt) {}
    public record ProductFilters(String tradeStatus,String auditStatus,Long productId,String keyword) {}
    public record ListedProduct(long productId,String title,java.math.BigDecimal price,String sellerNickname,
            boolean sellerEnabled,AuditStatus auditStatus,ProductTradeStatus tradeStatus,
            Long currentOrderId,OrderStatus currentOrderStatus,OffsetDateTime updatedAt) {}
    public PageResult<ListedProduct> products(ProductFilters filters,PageRequest page) {
        String from=" FROM products p JOIN users s ON s.id=p.seller_id LEFT JOIN orders o ON o.id=p.current_order_id AND o.product_id=p.id WHERE p.deleted_at IS NULL";
        var args=new ArrayList<Object>();
        if(!"all".equals(filters.tradeStatus())) {from+=" AND p.trade_status=?";args.add(filters.tradeStatus());}
        if(!"all".equals(filters.auditStatus())) {from+=" AND p.audit_status=?";args.add(filters.auditStatus());}
        if(filters.productId()!=null) {from+=" AND p.id=?";args.add(filters.productId());}
        if(!filters.keyword().isEmpty()) {
            from+=" AND p.title LIKE ? ESCAPE '!'";
            args.add("%"+filters.keyword().replace("!","!!").replace("%","!%").replace("_","!_")+"%");
        }
        long total=Objects.requireNonNull(jdbc.queryForObject("SELECT COUNT(*)"+from,Long.class,args.toArray()));
        args.add(page.size());args.add(page.offset());
        var items=jdbc.query("SELECT p.id,p.title,p.price,s.nickname,s.enabled,p.audit_status,p.trade_status,p.current_order_id,o.status AS order_status,p.updated_at"+from+
            " ORDER BY p.updated_at DESC,p.id DESC LIMIT ? OFFSET ?",(rs,n)->new ListedProduct(
                rs.getLong("id"),rs.getString("title"),rs.getBigDecimal("price"),rs.getString("nickname"),rs.getBoolean("enabled"),
                AuditStatus.valueOf(rs.getString("audit_status")),ProductTradeStatus.valueOf(rs.getString("trade_status")),
                rs.getObject("current_order_id",Long.class),rs.getString("order_status")==null?null:OrderStatus.valueOf(rs.getString("order_status")),
                rs.getObject("updated_at",LocalDateTime.class).atOffset(ZoneOffset.ofHours(8))),args.toArray());
        return PageResult.of(items,total,page);
    }
    public Optional<ProductView> product(long id) {
        return jdbc.query("SELECT * FROM products WHERE id=?",(rs,n)->new ProductView(rs.getLong("id"),rs.getString("title"),
            rs.getString("audit_status"),rs.getString("trade_status"),rs.getObject("current_order_id",Long.class)),id).stream().findFirst();
    }
    public int blockProduct(long id,long administrator,String reason,boolean sold) {
        return jdbc.update("""
            UPDATE products SET audit_status='BLOCKED',trade_status=?,current_order_id=NULL,
            audited_by=?,audited_at=CURRENT_TIMESTAMP(6),audit_note=?,updated_at=CURRENT_TIMESTAMP(6)
            WHERE id=? AND deleted_at IS NULL
            """,sold?"SOLD":"OFF_SHELF",administrator,reason,id);
    }
    public int log(long product,Long order,Long review,long administrator,String action,String reason) {
        return jdbc.update("INSERT INTO trade_moderation_logs(product_id,order_id,review_id,actor_id,action,reason) VALUES(?,?,?,?,?,?)",
            product,order,review,administrator,action,reason);
    }
    public List<Entry> history(long product) {
        return jdbc.query("SELECT * FROM trade_moderation_logs WHERE product_id=? ORDER BY id",(rs,n)->new Entry(
            rs.getLong("id"),rs.getString("action"),rs.getLong("actor_id"),rs.getString("reason"),
            rs.getObject("created_at",LocalDateTime.class).atOffset(ZoneOffset.ofHours(8))),product);
    }
}
