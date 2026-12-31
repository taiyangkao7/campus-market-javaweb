package com.campus.market.module.trade.repository;

import java.sql.*;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.*;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;
import com.campus.market.common.page.*;

@Repository
public class ReviewRepository {
    private final JdbcTemplate jdbc;
    public ReviewRepository(JdbcTemplate jdbc) {this.jdbc=jdbc;}
    public record Review(long reviewId,long orderId,int score,String content,boolean hidden,OffsetDateTime createdAt) {}
    public record OwnReview(long reviewId,long orderId,String titleSnapshot,int score,String content,boolean hidden,OffsetDateTime createdAt) {}
    public record ReceivedReview(long orderId,String titleSnapshot,String authorNickname,int score,String content,boolean hidden,OffsetDateTime createdAt) {}
    public record PublicReview(int score,String content,String authorNickname,OffsetDateTime createdAt) {}
    public record Evidence(long reviewId,long orderId,long productId,int score,String content,boolean hidden,Long hiddenBy,String hiddenReason) {}
    public record Summary(long count,java.math.BigDecimal averageScore) {}
    public record AdminReview(long reviewId,long orderId,String titleSnapshot,String sellerNickname,
            String authorNickname,int score,boolean hidden,OffsetDateTime createdAt) {}
    private static final RowMapper<Evidence> EVIDENCE=(rs,n)->new Evidence(rs.getLong("id"),rs.getLong("order_id"),rs.getLong("product_id"),
        rs.getInt("score"),rs.getString("content"),rs.getBoolean("hidden"),rs.getObject("hidden_by",Long.class),rs.getString("hidden_reason"));
    public Optional<Evidence> evidence(long id,boolean lock) {
        return jdbc.query("SELECT r.*,o.product_id FROM reviews r JOIN orders o ON o.id=r.order_id WHERE r.id=?"+(lock?" FOR UPDATE":""),EVIDENCE,id)
            .stream().findFirst();
    }
    public Review forOrder(long id) {
        return jdbc.query("SELECT * FROM reviews WHERE order_id=?",(rs,n)->new Review(rs.getLong("id"),id,rs.getInt("score"),
            rs.getBoolean("hidden")?null:rs.getString("content"),rs.getBoolean("hidden"),time(rs)),id).stream().findFirst().orElse(null);
    }
    public long insert(long order,long actor,int score,String content) {
        var key=new GeneratedKeyHolder();
        jdbc.update(c->{var s=c.prepareStatement("INSERT INTO reviews(order_id,author_id,score,content) VALUES(?,?,?,?)",new String[]{"id"});
            s.setLong(1,order);s.setLong(2,actor);s.setInt(3,score);s.setString(4,content);return s;},key);
        if(key.getKey()==null) throw new IllegalStateException("Missing review ID");
        return key.getKey().longValue();
    }
    public int hide(long id,long administrator,String reason) {
        return jdbc.update("UPDATE reviews SET hidden=TRUE,hidden_by=?,hidden_reason=? WHERE id=? AND hidden=FALSE",administrator,reason,id);
    }
    public PageResult<OwnReview> mine(long actor,PageRequest page) {
        long total=Objects.requireNonNull(jdbc.queryForObject("SELECT COUNT(*) FROM reviews WHERE author_id=?",Long.class,actor));
        var items=jdbc.query("SELECT r.*,o.title_snapshot FROM reviews r JOIN orders o ON o.id=r.order_id WHERE r.author_id=? ORDER BY r.created_at DESC,r.id DESC LIMIT ? OFFSET ?",
            (rs,n)->new OwnReview(rs.getLong("id"),rs.getLong("order_id"),rs.getString("title_snapshot"),rs.getInt("score"),
                rs.getBoolean("hidden")?null:rs.getString("content"),rs.getBoolean("hidden"),time(rs)),actor,page.size(),page.offset());
        return PageResult.of(items,total,page);
    }
    public PageResult<ReceivedReview> received(long seller,PageRequest page) {
        String from=" FROM reviews r JOIN orders o ON o.id=r.order_id JOIN users b ON b.id=r.author_id WHERE o.seller_id=? AND o.status='COMPLETED' AND r.author_id=o.buyer_id";
        long total=Objects.requireNonNull(jdbc.queryForObject("SELECT COUNT(*)"+from,Long.class,seller));
        var items=jdbc.query("SELECT r.score,CASE WHEN r.hidden=TRUE THEN NULL ELSE r.content END AS content,r.hidden,r.created_at,o.id AS order_id,o.title_snapshot,b.nickname AS author_nickname"+
            from+" ORDER BY r.created_at DESC,r.id DESC LIMIT ? OFFSET ?",(rs,n)->new ReceivedReview(
                rs.getLong("order_id"),rs.getString("title_snapshot"),rs.getString("author_nickname"),rs.getInt("score"),
                rs.getString("content"),rs.getBoolean("hidden"),time(rs)),seller,page.size(),page.offset());
        return PageResult.of(items,total,page);
    }
    // Seller-controlled product deletion must not remove completed transaction reviews or alter reputation.
    private static final String PUBLIC_FROM="""
        FROM reviews r JOIN orders o ON o.id=r.order_id JOIN products p ON p.id=o.product_id
        JOIN users s ON s.id=o.seller_id JOIN users b ON b.id=r.author_id
        WHERE o.seller_id=? AND o.status='COMPLETED' AND r.hidden=FALSE
        AND p.audit_status='APPROVED' AND s.enabled=TRUE
        """;
    public boolean sellerExists(long id) {
        return !jdbc.query("SELECT id FROM users WHERE id=? AND enabled=TRUE",(rs,n)->rs.getLong(1),id).isEmpty();
    }
    public Optional<String> sellerNickname(long id) {
        return jdbc.query("SELECT nickname FROM users WHERE id=? AND enabled=TRUE",(rs,n)->rs.getString(1),id).stream().findFirst();
    }
    public Summary publicSummary(long seller) {
        return jdbc.queryForObject("SELECT COUNT(*) AS total,AVG(r.score) AS average_score "+PUBLIC_FROM,(rs,n)->{
            var average=rs.getBigDecimal("average_score");
            return new Summary(rs.getLong("total"),average==null?null:average.setScale(1,java.math.RoundingMode.HALF_UP));
        },seller);
    }
    public PageResult<AdminReview> administration(String visibility,Long orderId,PageRequest page) {
        String from=" FROM reviews r JOIN orders o ON o.id=r.order_id JOIN users s ON s.id=o.seller_id JOIN users b ON b.id=r.author_id WHERE 1=1";
        var args=new ArrayList<Object>();
        if(!"all".equals(visibility)) {from+=" AND r.hidden=?";args.add("hidden".equals(visibility));}
        if(orderId!=null) {from+=" AND r.order_id=?";args.add(orderId);}
        long total=Objects.requireNonNull(jdbc.queryForObject("SELECT COUNT(*)"+from,Long.class,args.toArray()));
        args.add(page.size());args.add(page.offset());
        var items=jdbc.query("SELECT r.id,r.order_id,r.score,r.hidden,r.created_at,o.title_snapshot,s.nickname AS seller,b.nickname AS author"+from+" ORDER BY r.created_at DESC,r.id DESC LIMIT ? OFFSET ?",
            (rs,n)->new AdminReview(rs.getLong("id"),rs.getLong("order_id"),rs.getString("title_snapshot"),rs.getString("seller"),rs.getString("author"),
                rs.getInt("score"),rs.getBoolean("hidden"),time(rs)),args.toArray());
        return PageResult.of(items,total,page);
    }
    public PageResult<PublicReview> publicForSeller(long seller,PageRequest page) {
        long total=Objects.requireNonNull(jdbc.queryForObject("SELECT COUNT(*) "+PUBLIC_FROM,Long.class,seller));
        var items=jdbc.query("SELECT r.score,r.content,r.created_at,b.nickname AS author_nickname "+PUBLIC_FROM+" ORDER BY r.created_at DESC,r.id DESC LIMIT ? OFFSET ?",
            (rs,n)->new PublicReview(rs.getInt("score"),rs.getString("content"),rs.getString("author_nickname"),time(rs)),seller,page.size(),page.offset());
        return PageResult.of(items,total,page);
    }
    private static OffsetDateTime time(ResultSet rs) throws SQLException {
        return rs.getObject("created_at",LocalDateTime.class).atOffset(ZoneOffset.ofHours(8));
    }
}
