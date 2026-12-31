package com.campus.market.module.product.repository;

import java.time.ZoneOffset;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;
import com.campus.market.common.page.*;
import com.campus.market.common.status.*;
import com.campus.market.module.product.dto.ProductForm;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import com.campus.market.module.catalog.dto.PublicImage;

@Repository
public class ProductRepository {
    private final JdbcTemplate jdbc;
    public ProductRepository(JdbcTemplate jdbc) { this.jdbc=jdbc; }

    public record OwnProduct(long id, String title, BigDecimal price,
            AuditStatus auditStatus, ProductTradeStatus tradeStatus,
            String categoryName, String areaName, String imageUrl, OffsetDateTime createdAt,
            boolean editable,boolean offShelfAllowed,boolean republishAllowed,boolean deleteAllowed,Integer building) {}

    public boolean lockEnabledDictionaries(long categoryId,long areaId) {
        var categories=jdbc.query("SELECT id FROM categories WHERE id=? AND enabled=TRUE FOR UPDATE",
                (rs,n)->rs.getLong(1),categoryId);
        if(categories.isEmpty()) return false;
        return !jdbc.query("SELECT id FROM meeting_areas WHERE id=? AND enabled=TRUE FOR UPDATE",
                (rs,n)->rs.getLong(1),areaId).isEmpty();
    }

    public long insert(long sellerId,ProductForm form,String imagePath) {
        var keys=new GeneratedKeyHolder();
        jdbc.update(connection->{
            var statement=connection.prepareStatement("""
                INSERT INTO products(seller_id,title,category_id,area_id,price,
                    condition_text,description,image_path,course_name,major,edition,isbn,
                    building_number,audit_status,trade_status,current_order_id)
                VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,'PENDING','ON_SALE',NULL)
                """,new String[]{"id"});
            statement.setLong(1,sellerId);
            statement.setString(2,form.getTitle());
            statement.setLong(3,form.getCategoryId());
            statement.setLong(4,form.getAreaId());
            statement.setBigDecimal(5,form.getPrice());
            statement.setString(6,form.getConditionText());
            statement.setString(7,form.getDescription());
            statement.setString(8,imagePath);
            statement.setString(9,form.getCourseName());
            statement.setString(10,form.getMajor());
            statement.setString(11,form.getEdition());
            statement.setString(12,form.getIsbn());
            statement.setObject(13,form.getBuilding());
            return statement;
        },keys);
        Number id=keys.getKey();
        if(id==null) throw new IllegalStateException("商品编号未生成");
        return id.longValue();
    }

    public PageResult<OwnProduct> mine(long sellerId,PageRequest page) {
        long total=jdbc.queryForObject("SELECT COUNT(*) FROM products WHERE seller_id=? AND deleted_at IS NULL",Long.class,sellerId);
        var items=jdbc.query("""
            SELECT p.id,p.title,p.price,p.audit_status,p.trade_status,p.created_at,p.image_path,p.building_number,
                   c.name category_name,a.name area_name,
                   CASE WHEN p.current_order_id IS NULL AND p.trade_status<>'ORDERED'
                       AND NOT EXISTS(SELECT 1 FROM orders o WHERE o.product_id=p.id
                           AND o.status IN ('PENDING_CONFIRMATION','WAITING_HANDOVER'))
                       THEN TRUE ELSE FALSE END unoccupied
            FROM products p JOIN categories c ON c.id=p.category_id
                 JOIN meeting_areas a ON a.id=p.area_id
            WHERE p.seller_id=? AND p.deleted_at IS NULL
            ORDER BY p.created_at DESC,p.id DESC LIMIT ? OFFSET ?
            """,(rs,n)->new OwnProduct(rs.getLong("id"),rs.getString("title"),
                rs.getBigDecimal("price"),AuditStatus.valueOf(rs.getString("audit_status")),
                ProductTradeStatus.valueOf(rs.getString("trade_status")),
                rs.getString("category_name"),rs.getString("area_name"),PublicImage.safeUrl(rs.getString("image_path")),
                rs.getTimestamp("created_at").toLocalDateTime().atOffset(ZoneOffset.ofHours(8)),
                rs.getBoolean("unoccupied") && !"SOLD".equals(rs.getString("trade_status")) && !"BLOCKED".equals(rs.getString("audit_status")),
                rs.getBoolean("unoccupied") && "ON_SALE".equals(rs.getString("trade_status")) && !"BLOCKED".equals(rs.getString("audit_status")),
                rs.getBoolean("unoccupied") && "OFF_SHELF".equals(rs.getString("trade_status")) && !"BLOCKED".equals(rs.getString("audit_status")),
                rs.getBoolean("unoccupied"),rs.getObject("building_number",Integer.class)) ,
            sellerId,page.size(),page.offset());
        return PageResult.of(items,total,page);
    }

    public record Editable(long sellerId,boolean deleted,boolean editable,ProductForm form) {}

    public Optional<Editable> form(long productId) {
        return jdbc.query("""
            SELECT p.*,
                CASE WHEN p.current_order_id IS NULL AND p.trade_status NOT IN ('ORDERED','SOLD')
                    AND p.audit_status<>'BLOCKED'
                    AND NOT EXISTS(SELECT 1 FROM orders o WHERE o.product_id=p.id
                        AND o.status IN ('PENDING_CONFIRMATION','WAITING_HANDOVER'))
                    THEN TRUE ELSE FALSE END editable
            FROM products p WHERE p.id=?
            """,(rs,n)->{
                var form=new ProductForm();
                form.setTitle(rs.getString("title")); form.setCategoryId(rs.getLong("category_id"));
                form.setAreaId(rs.getLong("area_id")); form.setBuilding(rs.getObject("building_number",Integer.class)); form.setPrice(rs.getBigDecimal("price"));
                form.setConditionText(rs.getString("condition_text")); form.setDescription(rs.getString("description"));
                form.setCourseName(rs.getString("course_name")); form.setMajor(rs.getString("major"));
                form.setEdition(rs.getString("edition")); form.setIsbn(rs.getString("isbn"));
                return new Editable(rs.getLong("seller_id"),rs.getTimestamp("deleted_at")!=null,rs.getBoolean("editable"),form);
            },productId).stream().findFirst();
    }

    /** Only call from TradeStateService after locking/authorizing this product. */
    public int updateContent(long id,ProductForm form,String cover) {
        return jdbc.update("""
            UPDATE products SET title=?,category_id=?,area_id=?,building_number=?,price=?,condition_text=?,description=?,
                image_path=?,course_name=?,major=?,edition=?,isbn=?,audit_status='PENDING',updated_at=CURRENT_TIMESTAMP
            WHERE id=? AND deleted_at IS NULL
            """,form.getTitle(),form.getCategoryId(),form.getAreaId(),form.getBuilding(),form.getPrice(),form.getConditionText(),
            form.getDescription(),cover,form.getCourseName(),form.getMajor(),form.getEdition(),form.getIsbn(),id);
    }
}
