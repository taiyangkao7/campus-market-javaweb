package com.campus.market.module.wanted.repository;

import java.sql.*;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;
import com.campus.market.common.page.*;
import com.campus.market.common.status.WantedStatus;
import com.campus.market.module.wanted.dto.*;

@Repository
public class WantedRepository {
    private static final String FROM=" FROM wanted_posts w JOIN users u ON u.id=w.user_id JOIN categories c ON c.id=w.category_id JOIN meeting_areas a ON a.id=w.area_id ";
    private static final String SELECT="SELECT w.id,w.title,w.category_id,c.name category_name,w.budget,w.area_id,a.name area_name,w.description,u.nickname owner_nickname,w.created_at,w.status,w.updated_at,w.resolved_at,w.closed_at,w.close_reason";
    private final JdbcTemplate jdbc;
    public WantedRepository(JdbcTemplate jdbc) { this.jdbc=jdbc; }
    public record Ownership(long userId,WantedStatus status) { }
    public Optional<Ownership> ownership(long id,boolean lock) {
        return jdbc.query("SELECT user_id,status FROM wanted_posts WHERE id=?"+(lock ? " FOR UPDATE" : ""),
                (rs,n)->new Ownership(rs.getLong(1),WantedStatus.valueOf(rs.getString(2))),id).stream().findFirst();
    }
    public boolean validDictionary(String table,long id) {
        // Only internal fixed names are accepted, never request strings.
        if(!Set.of("categories","meeting_areas").contains(table)) throw new IllegalArgumentException();
        return !jdbc.query("SELECT id FROM "+table+" WHERE id=? AND enabled=TRUE FOR UPDATE",(rs,n)->rs.getLong(1),id).isEmpty();
    }
    public long create(long userId,WantedForm form) {
        var keys=new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var statement=connection.prepareStatement("INSERT INTO wanted_posts(user_id,title,category_id,budget,area_id,description) VALUES(?,?,?,?,?,?)",new String[]{"id"});
            statement.setLong(1,userId); statement.setString(2,form.getTitle()); statement.setLong(3,form.getCategoryId());
            statement.setBigDecimal(4,form.getBudget()); statement.setLong(5,form.getAreaId()); statement.setString(6,form.getDescription());
            return statement;
        },keys);
        return Objects.requireNonNull(keys.getKey()).longValue();
    }
    public int update(long id,long userId,WantedForm form) {
        return jdbc.update("UPDATE wanted_posts SET title=?,category_id=?,budget=?,area_id=?,description=?,updated_at=CURRENT_TIMESTAMP WHERE id=? AND user_id=? AND status='OPEN'",
            form.getTitle(),form.getCategoryId(),form.getBudget(),form.getAreaId(),form.getDescription(),id,userId);
    }
    public int resolve(long id) {
        return jdbc.update("UPDATE wanted_posts SET status='RESOLVED',resolved_at=CURRENT_TIMESTAMP,updated_at=CURRENT_TIMESTAMP WHERE id=? AND status='OPEN'",id);
    }
    public int close(long id,long actorId,String reason) {
        // These immutable terminal fields retain who closed it, when, and why.
        return jdbc.update("UPDATE wanted_posts SET status='CLOSED',closed_by=?,close_reason=?,closed_at=CURRENT_TIMESTAMP,updated_at=CURRENT_TIMESTAMP WHERE id=? AND status='OPEN'",actorId,reason,id);
    }
    public Optional<PublicWanted> visible(long id) {
        return jdbc.query(SELECT+FROM+" WHERE w.id=? AND w.status='OPEN'",this::publicRow,id).stream().findFirst();
    }
    public Optional<OwnWanted> own(long id,long userId) {
        return jdbc.query(SELECT+FROM+" WHERE w.id=? AND w.user_id=?",this::ownRow,id,userId).stream().findFirst();
    }
    public PageResult<PublicWanted> search(WantedSearch search) {
        var args=new ArrayList<Object>(); var where=new StringBuilder(" WHERE w.status='OPEN'");
        if(search.categoryId()!=null) { where.append(" AND w.category_id=?"); args.add(search.categoryId()); }
        if(search.areaId()!=null) { where.append(" AND w.area_id=?"); args.add(search.areaId()); }
        if(search.minBudget()!=null) { where.append(" AND w.budget>=?"); args.add(search.minBudget()); }
        if(search.maxBudget()!=null) { where.append(" AND w.budget<=?"); args.add(search.maxBudget()); }
        if(search.keyword()!=null) {
            where.append(" AND (LOWER(w.title) LIKE LOWER(?) ESCAPE '!' OR LOWER(w.description) LIKE LOWER(?) ESCAPE '!')");
            String pattern="%"+search.keyword().replace("!","!!").replace("%","!%").replace("_","!_")+"%";
            args.add(pattern); args.add(pattern);
        }
        long total=jdbc.queryForObject("SELECT COUNT(*) FROM wanted_posts w"+where,Long.class,args.toArray());
        var page=search.paging(); args.add(page.size()); args.add(page.offset());
        return PageResult.of(jdbc.query(SELECT+FROM+where+" ORDER BY w.created_at DESC,w.id DESC LIMIT ? OFFSET ?",this::publicRow,args.toArray()),total,page);
    }
    public PageResult<OwnWanted> mine(long userId,WantedStatus status,PageRequest page) {
        String where=" WHERE w.user_id=?"+(status==null ? "" : " AND w.status=?");
        var args=new ArrayList<Object>(); args.add(userId); if(status!=null) args.add(status.name());
        long total=jdbc.queryForObject("SELECT COUNT(*) FROM wanted_posts w"+where,Long.class,args.toArray());
        args.add(page.size()); args.add(page.offset());
        return PageResult.of(jdbc.query(SELECT+FROM+where+" ORDER BY w.created_at DESC,w.id DESC LIMIT ? OFFSET ?",this::ownRow,args.toArray()),total,page);
    }
    private PublicWanted publicRow(ResultSet rs,int n) throws SQLException {
        return new PublicWanted(rs.getLong("id"),rs.getString("title"),rs.getLong("category_id"),rs.getString("category_name"),
            rs.getBigDecimal("budget"),rs.getLong("area_id"),rs.getString("area_name"),rs.getString("description"),rs.getString("owner_nickname"),time(rs,"created_at"));
    }
    private OwnWanted ownRow(ResultSet rs,int n) throws SQLException {
        return new OwnWanted(publicRow(rs,n),WantedStatus.valueOf(rs.getString("status")),time(rs,"updated_at"),time(rs,"resolved_at"),time(rs,"closed_at"),rs.getString("close_reason"));
    }
    private static OffsetDateTime time(ResultSet rs,String column) throws SQLException {
        var timestamp=rs.getTimestamp(column); return timestamp==null ? null : timestamp.toLocalDateTime().atOffset(ZoneOffset.ofHours(8));
    }
}
