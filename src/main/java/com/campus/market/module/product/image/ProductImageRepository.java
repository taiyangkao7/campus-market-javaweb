package com.campus.market.module.product.image;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class ProductImageRepository {
    private final JdbcTemplate jdbc;
    public ProductImageRepository(JdbcTemplate jdbc) { this.jdbc=jdbc; }
    public record Upload(String imagePath,String storedName,long ownerId,Long productId,boolean unexpired) {}
    public void insert(long owner,ProductImageStorage.Prepared image) {
        jdbc.update("""
            INSERT INTO product_image_uploads(image_path,stored_name,owner_id,content_type,size_bytes,expires_at)
            VALUES(?,?,?,?,?,TIMESTAMPADD(HOUR,24,CURRENT_TIMESTAMP))
            """,path(image.storedName()),image.storedName(),owner,image.contentType(),image.bytes().length);
    }
    public Optional<Upload> lock(String path) {
        return jdbc.query("""
            SELECT image_path,stored_name,owner_id,product_id,
                   (expires_at>CURRENT_TIMESTAMP) unexpired
            FROM product_image_uploads WHERE image_path=? FOR UPDATE
            """,(rs,n)->new Upload(rs.getString("image_path"),rs.getString("stored_name"),
                rs.getLong("owner_id"),rs.getObject("product_id",Long.class),rs.getBoolean("unexpired")),path)
            .stream().findFirst();
    }
    public int attach(String path,long owner,long productId,int position) {
        return jdbc.update("""
            UPDATE product_image_uploads SET product_id=?,sort_order=?
            WHERE image_path=? AND owner_id=?
              AND (product_id=? OR (product_id IS NULL AND expires_at>CURRENT_TIMESTAMP))
            """,productId,position,path,owner,productId);
    }
    public List<String> attached(long productId,long ownerId) {
        return jdbc.query("SELECT image_path FROM product_image_uploads WHERE product_id=? AND owner_id=? ORDER BY sort_order,image_path",
            (rs,n)->rs.getString(1),productId,ownerId);
    }
    public Optional<Upload> lookup(String path) {
        return jdbc.query("""
            SELECT image_path,stored_name,owner_id,product_id,(expires_at>CURRENT_TIMESTAMP) unexpired
            FROM product_image_uploads WHERE image_path=?
            """,(rs,n)->new Upload(rs.getString("image_path"),rs.getString("stored_name"),
                rs.getLong("owner_id"),rs.getObject("product_id",Long.class),rs.getBoolean("unexpired")),path)
            .stream().findFirst();
    }
    public void detachAll(long productId) {
        jdbc.update("""
            UPDATE product_image_uploads SET product_id=NULL,sort_order=NULL,
                expires_at=TIMESTAMPADD(HOUR,24,CURRENT_TIMESTAMP)
            WHERE product_id=?
            """,productId);
    }
    public List<String> publicGallery(long productId) {
        return jdbc.query("""
            SELECT i.image_path FROM product_image_uploads i JOIN products p ON p.id=i.product_id
            WHERE p.id=? AND p.deleted_at IS NULL AND p.audit_status='APPROVED'
              AND p.trade_status='ON_SALE' AND i.owner_id=p.seller_id
            ORDER BY i.sort_order,i.image_path
            """,(rs,n)->rs.getString(1),productId);
    }
    public record Readable(String storedName,String contentType,long ownerId,boolean unexpired,boolean publicVisible) {}
    public Optional<Readable> find(String name) {
        return jdbc.query("""
            SELECT i.stored_name,i.content_type,i.owner_id,
                (i.product_id IS NOT NULL OR i.expires_at>CURRENT_TIMESTAMP) unexpired,
                CASE WHEN p.id IS NOT NULL AND p.seller_id=i.owner_id AND p.deleted_at IS NULL
                    AND p.audit_status='APPROVED' AND p.trade_status='ON_SALE'
                    THEN TRUE ELSE FALSE END public_visible
            FROM product_image_uploads i LEFT JOIN products p ON p.id=i.product_id
            WHERE i.stored_name=?
            """,(rs,n)->new Readable(rs.getString("stored_name"),rs.getString("content_type"),
                rs.getLong("owner_id"),rs.getBoolean("unexpired"),rs.getBoolean("public_visible")),name)
            .stream().findFirst();
    }
    public List<Upload> expiredForUpdate() {
        return jdbc.query("""
            SELECT image_path,stored_name,owner_id,product_id
            FROM product_image_uploads WHERE product_id IS NULL AND expires_at<=CURRENT_TIMESTAMP
            ORDER BY expires_at,image_path LIMIT 100 FOR UPDATE
            """,(rs,n)->new Upload(rs.getString("image_path"),rs.getString("stored_name"),rs.getLong("owner_id"),null,false));
    }
    public void deleteExpired(String path) {
        jdbc.update("DELETE FROM product_image_uploads WHERE image_path=? AND product_id IS NULL AND expires_at<=CURRENT_TIMESTAMP",path);
    }
    public static String path(String storedName) { return "/uploads/products/"+storedName; }
}
