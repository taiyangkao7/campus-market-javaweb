package com.campus.market.module.trade.repository;

import java.math.BigDecimal;
import java.sql.*;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.*;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;
import com.campus.market.common.page.*;
import com.campus.market.common.status.OrderStatus;

@Repository
public class OrderRepository {
    private final JdbcTemplate jdbc;
    public OrderRepository(JdbcTemplate jdbc) { this.jdbc=jdbc; }
    public record Order(long id,long productId,long buyerId,long sellerId,OrderStatus status) {}
    public record Change(long id,long orderId,long requesterId,String kind,String status,String reason,
            Long proposedAreaId,Integer proposedBuilding,LocalDateTime proposedTime) {}
    public record OwnOrder(long id,long productId,String titleSnapshot,BigDecimal priceSnapshot,
            OrderStatus status,String partyRole,String buyerNickname,String sellerNickname,
            String meetingAreaName,Integer meetingBuilding,OffsetDateTime meetingTime,OffsetDateTime createdAt,
            OffsetDateTime completedAt,OffsetDateTime endedAt,Long meetingAreaId,
            Long productAreaId,String productAreaName,Integer productBuilding) {}
    public record PendingChange(long requestId,String kind,String status,String reason,boolean requestedByMe,
            String proposedAreaName,Integer proposedBuilding,OffsetDateTime proposedTime) {}
    public record ActionLog(long id,String action,String actionLabel,String fromStatus,String toStatus,
            String reason,OffsetDateTime createdAt) {}
    public record Detail(OwnOrder order,PendingChange pendingChange,List<ActionLog> logs,ReviewRepository.Review review) {}
    private static final RowMapper<Order> ORDER=(rs,n)->new Order(rs.getLong("id"),rs.getLong("product_id"),
        rs.getLong("buyer_id"),rs.getLong("seller_id"),OrderStatus.valueOf(rs.getString("status")));
    private static final RowMapper<Change> CHANGE=(rs,n)->new Change(rs.getLong("id"),rs.getLong("order_id"),
        rs.getLong("requester_id"),rs.getString("kind"),rs.getString("status"),rs.getString("reason"),
        rs.getObject("proposed_area_id",Long.class),rs.getObject("proposed_building",Integer.class),rs.getObject("proposed_time",LocalDateTime.class));
    public Optional<Order> find(long id) {
        return jdbc.query("SELECT id,product_id,buyer_id,seller_id,status FROM orders WHERE id=?",ORDER,id).stream().findFirst();
    }
    public Optional<Order> lock(long id) {
        return jdbc.query("SELECT id,product_id,buyer_id,seller_id,status FROM orders WHERE id=? FOR UPDATE",ORDER,id).stream().findFirst();
    }
    public Optional<Change> findChange(long id) {
        return jdbc.query("SELECT * FROM order_change_requests WHERE id=?",CHANGE,id).stream().findFirst();
    }
    public Optional<Change> lockChange(long id) {
        return jdbc.query("SELECT * FROM order_change_requests WHERE id=? FOR UPDATE",CHANGE,id).stream().findFirst();
    }
    public boolean hasPendingChange(long orderId) {
        return !jdbc.query("SELECT id FROM order_change_requests WHERE order_id=? AND status='PENDING' ORDER BY id FOR UPDATE",
            (rs,n)->rs.getLong(1),orderId).isEmpty();
    }
    public List<Order> activeForUpdate(long productId) {
        return jdbc.query("SELECT * FROM orders WHERE product_id=? AND status IN ('PENDING_CONFIRMATION','WAITING_HANDOVER') ORDER BY id FOR UPDATE",ORDER,productId);
    }
    public boolean lockEnabledArea(long id) {
        return !jdbc.query("SELECT id FROM meeting_areas WHERE id=? AND enabled=TRUE FOR UPDATE",(rs,n)->rs.getLong(1),id).isEmpty();
    }
    public long insertAppointment(long orderId,long actor,String reason,long area,Integer building,LocalDateTime time) {
        var key=new GeneratedKeyHolder();
        jdbc.update(c->{
            var s=c.prepareStatement("INSERT INTO order_change_requests(order_id,requester_id,kind,reason,proposed_area_id,proposed_building,proposed_time) VALUES(?,?,'APPOINTMENT',?,?,?,?)",new String[]{"id"});
            s.setLong(1,orderId);s.setLong(2,actor);s.setString(3,reason);s.setLong(4,area);s.setObject(5,building);s.setObject(6,time);return s;
        },key);
        if(key.getKey()==null) throw new IllegalStateException("Missing request ID");
        return key.getKey().longValue();
    }
    public int appointment(long id,long area,Integer building,LocalDateTime time) {
        return jdbc.update("UPDATE orders SET meeting_area_id=?,meeting_building=?,meeting_time=?,updated_at=CURRENT_TIMESTAMP(6) WHERE id=? AND status='WAITING_HANDOVER'",area,building,time,id);
    }
    public long insertCancellation(long orderId,long actor,String reason) {
        var key=new GeneratedKeyHolder();
        jdbc.update(c->{
            var s=c.prepareStatement("""
                INSERT INTO order_change_requests(order_id,requester_id,kind,status,reason)
                VALUES(?,?,'CANCELLATION','PENDING',?)
                """,new String[]{"id"});
            s.setLong(1,orderId);s.setLong(2,actor);s.setString(3,reason);return s;
        },key);
        if(key.getKey()==null) throw new IllegalStateException("Missing request ID");
        return key.getKey().longValue();
    }
    public int respond(long id,long actor,String status) {
        return jdbc.update("""
            UPDATE order_change_requests SET status=?,responded_by=?,responded_at=CURRENT_TIMESTAMP(6)
            WHERE id=? AND status='PENDING'
            """,status,actor,id);
    }
    public int transition(long id,OrderStatus from,OrderStatus to) {
        return jdbc.update("""
            UPDATE orders SET status=?,updated_at=CURRENT_TIMESTAMP(6),
            completed_at=CASE WHEN ?='COMPLETED' THEN CURRENT_TIMESTAMP(6) ELSE completed_at END,
            ended_at=CASE WHEN ? IN('COMPLETED','CANCELLED','REJECTED','ADMIN_CLOSED') THEN CURRENT_TIMESTAMP(6) ELSE ended_at END
            WHERE id=? AND status=?
            """,to.name(),to.name(),to.name(),id,from.name());
    }
    public void voidPending(long orderId) {
        jdbc.update("UPDATE order_change_requests SET status='VOIDED' WHERE order_id=? AND status='PENDING'",orderId);
    }
    public int log(long orderId,long actor,String action,OrderStatus from,OrderStatus to,String reason) {
        return jdbc.update("""
            INSERT INTO order_action_logs(order_id,actor_id,action,from_status,to_status,reason)
            VALUES(?,?,?,?,?,?)
            """,orderId,actor,action,from.name(),to.name(),reason);
    }
    public boolean actionExists(long orderId,long actor,String action) {
        // Locking read also works inside an outer REPEATABLE READ transaction.
        return !jdbc.query("SELECT id FROM order_action_logs WHERE order_id=? AND actor_id=? AND action=? FOR UPDATE",
            (rs,n)->rs.getLong(1),orderId,actor,action).isEmpty();
    }
    private static final String VIEW="""
        SELECT o.*,b.nickname AS buyer_nickname,s.nickname AS seller_nickname,a.name AS meeting_area_name,
            p.area_id AS product_area_id,pa.name AS product_area_name,p.building_number AS product_building
        FROM orders o JOIN users b ON b.id=o.buyer_id JOIN users s ON s.id=o.seller_id
        JOIN products p ON p.id=o.product_id JOIN meeting_areas pa ON pa.id=p.area_id
        LEFT JOIN meeting_areas a ON a.id=o.meeting_area_id
        """;
    public PageResult<OwnOrder> mine(long actor,PageRequest page,OrderStatus status) {
        String where=" WHERE (o.buyer_id=? OR o.seller_id=?)"+(status==null?"":" AND o.status=?");
        var args=new ArrayList<Object>(List.of(actor,actor));
        if(status!=null) args.add(status.name());
        long total=Objects.requireNonNull(jdbc.queryForObject("SELECT COUNT(*) FROM orders o"+where,Long.class,args.toArray()));
        args.add(page.size());args.add(page.offset());
        var items=jdbc.query(VIEW+where+" ORDER BY o.created_at DESC,o.id DESC LIMIT ? OFFSET ?",
            (rs,n)->own(rs,actor),args.toArray());
        return PageResult.of(items,total,page);
    }
    public OwnOrder ownView(long id,long actor) {
        return jdbc.query(VIEW+" WHERE o.id=? AND (o.buyer_id=? OR o.seller_id=?)",
            (rs,n)->own(rs,actor),id,actor,actor).stream().findFirst().orElseThrow();
    }
    public PendingChange pending(long orderId,long actor) {
        return jdbc.query("SELECT r.*,a.name AS proposed_area_name FROM order_change_requests r LEFT JOIN meeting_areas a ON a.id=r.proposed_area_id WHERE r.order_id=? AND r.status='PENDING'",
            (rs,n)->new PendingChange(rs.getLong("id"),rs.getString("kind"),rs.getString("status"),
                rs.getString("reason"),rs.getLong("requester_id")==actor,rs.getString("proposed_area_name"),rs.getObject("proposed_building",Integer.class),time(rs,"proposed_time")),orderId).stream().findFirst().orElse(null);
    }
    public List<ActionLog> logs(Order order) {
        return jdbc.query("SELECT * FROM order_action_logs WHERE order_id=? ORDER BY id", (rs,n)->{
            String action=rs.getString("action");
            long actor=rs.getLong("actor_id");
            String party=actor==order.buyerId()?"买家":actor==order.sellerId()?"卖家":"交易方";
            return new ActionLog(rs.getLong("id"),action,label(action,party),
                rs.getString("from_status"),rs.getString("to_status"),rs.getString("reason"),time(rs,"created_at"));
        },order.id());
    }
    private static OwnOrder own(ResultSet rs,long actor) throws SQLException {
        return new OwnOrder(rs.getLong("id"),rs.getLong("product_id"),rs.getString("title_snapshot"),
            rs.getBigDecimal("price_snapshot"),OrderStatus.valueOf(rs.getString("status")),
            actor==rs.getLong("buyer_id")?"BUYER":"SELLER",rs.getString("buyer_nickname"),rs.getString("seller_nickname"),
            rs.getString("meeting_area_name"),rs.getObject("meeting_building",Integer.class),time(rs,"meeting_time"),time(rs,"created_at"),time(rs,"completed_at"),time(rs,"ended_at"),
            rs.getObject("meeting_area_id",Long.class),rs.getObject("product_area_id",Long.class),rs.getString("product_area_name"),rs.getObject("product_building",Integer.class));
    }
    private static OffsetDateTime time(ResultSet rs,String name) throws SQLException {
        var time=rs.getObject(name,LocalDateTime.class);
        return time==null?null:time.atOffset(ZoneOffset.ofHours(8));
    }
    private static String label(String action,String party) {
        return switch(action) {
            case "REQUEST_ORDER" -> "买家申请购买";
            case "ACCEPT_ORDER" -> "卖家接受申请";
            case "REJECT_ORDER" -> "卖家拒绝申请";
            case "CANCEL_ORDER" -> "买家取消申请";
            case "REQUEST_CANCELLATION" -> "提出协商取消";
            case "ACCEPT_CANCELLATION" -> "另一方同意取消";
            case "REJECT_CANCELLATION" -> "另一方拒绝取消";
            case "COMPLETE_ORDER" -> "买家确认交易完成";
            case "ADMIN_CLOSE_ORDER" -> "管理员强制下架并关闭订单";
            case "REQUEST_APPOINTMENT" -> party+"提出交接预约";
            case "ACCEPT_APPOINTMENT" -> party+"同意预约";
            case "REJECT_APPOINTMENT" -> party+"拒绝预约";
            case "CREATE_REVIEW" -> "买家提交评价";
            default -> "订单状态变更";
        };
    }
}
