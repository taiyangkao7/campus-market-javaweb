package com.campus.market.module.trade.service;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.validation.annotation.Validated;
import org.springframework.transaction.annotation.Isolation;
import com.campus.market.module.product.dto.ProductForm;
import com.campus.market.module.product.repository.ProductRepository;
import com.campus.market.module.product.image.ProductImageService;
import org.springframework.transaction.annotation.Transactional;

import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.auth.ActorAccess;
import com.campus.market.common.auth.SessionUser;
import com.campus.market.common.exception.BusinessException;
import com.campus.market.common.status.AuditStatus;
import com.campus.market.common.status.OrderStatus;
import com.campus.market.common.status.ProductTradeStatus;
import com.campus.market.module.trade.repository.TradeRepository;
import com.campus.market.module.trade.repository.OrderRepository;
import com.campus.market.module.trade.repository.TradeModerationRepository;
import java.time.*;
import com.campus.market.module.statistics.repository.StatisticsChartRepository;
import com.campus.market.module.audit.repository.ProductAuditRepository;

@Service
@Validated
public class TradeStateService {

    private final ProductRepository products;
    private final ProductImageService images;
    private final TradeRepository trades;
    private final ActorAccess access;
    private final OrderRepository orders;
    private final StatisticsChartRepository statistics;
    private final ProductAuditRepository audits;
    private final TradeModerationRepository moderation;

    public TradeStateService(
        TradeRepository trades,
        ActorAccess access,
        ProductRepository products, ProductImageService images, ProductAuditRepository audits,
        OrderRepository orders, StatisticsChartRepository statistics,TradeModerationRepository moderation) {
        this.trades = trades;
        this.access = access;
        this.products = products;
        this.images = images;
        this.orders = orders;
        this.statistics = statistics;
        this.audits = audits;
        this.moderation=moderation;
    }

    /** C's audit and B's owner operations share the same product lock and state boundary. */
    @Transactional(isolation=Isolation.READ_COMMITTED, rollbackFor=Exception.class)
    public void reviewProduct(SessionUser actor,long productId,boolean approved,String note) {
        access.admin(actor);
        var product=trades.lockProduct(productId).orElseThrow(()->fail(ErrorCode.NOT_FOUND));
        var administrator=access.admin(actor);
        requireExisting(product);
        requireUnoccupied(product);
        if(product.auditStatus()!=AuditStatus.PENDING) throw fail(ErrorCode.STATE_CONFLICT);
        requireOne(audits.decide(productId,approved ? AuditStatus.APPROVED : AuditStatus.REJECTED,administrator.id(),note));
    }

    public record State(
        long orderId,
        long productId,
        OrderStatus status) {
    }

    @Transactional(rollbackFor = Exception.class)
    public State createOrder(SessionUser actor, long productId) {
        if (productId <= 0) {
            throw fail(ErrorCode.INVALID_ARGUMENT);
        }

        access.active(actor);

        // 先锁商品，后续订单与日志均在同一个事务中。
        var product = trades.lockProduct(productId)
            .orElseThrow(() -> fail(ErrorCode.NOT_FOUND));

        // 商品锁之后按用户编号升序锁定双方账号，读取最新已提交状态。
        // 普通SELECT在MySQL REPEATABLE READ中会复用首次身份检查的旧快照。
        var participants = trades.lockEnabledParticipants(actor.id(), product.sellerId());
        var buyer = participants.stream().filter(user -> user.id() == actor.id()).findFirst()
            .orElseThrow(() -> fail(ErrorCode.LOGIN_REQUIRED));
        if (buyer.credentialVersion() != actor.credentialVersion()) {
            throw fail(ErrorCode.LOGIN_REQUIRED);
        }

        if (product.deleted() || product.auditStatus() != AuditStatus.APPROVED) {
            throw fail(ErrorCode.NOT_FOUND);
        }

        if (product.sellerId() == buyer.id()) {
            throw fail(ErrorCode.FORBIDDEN);
        }

        if (product.tradeStatus() != ProductTradeStatus.ON_SALE
            || product.currentOrderId() != null) {
            throw fail(ErrorCode.STATE_CONFLICT);
        }

        if (trades.hasHidingReportForUpdate(productId)) {
            throw fail(ErrorCode.NOT_FOUND);
        }

        if (participants.stream().noneMatch(user -> user.id() == product.sellerId())) {
            throw fail(ErrorCode.STATE_CONFLICT);
        }

        try {
            requireOne(trades.reserveProduct(productId, buyer.id()));

            // 标题和价格取锁定后的商品，客户端不能指定。
            long orderId = trades.insertOrder(product, buyer.id());

            requireOne(trades.linkOrder(productId, orderId));
            requireOne(trades.appendCreationLog(orderId, buyer.id()));

            return new State(
                orderId,
                productId,
                OrderStatus.PENDING_CONFIRMATION);
        } catch (DuplicateKeyException exception) {
            // 唯一约束冲突时，整个事务回滚。
            throw fail(ErrorCode.STATE_CONFLICT);
        }
    }

    public record ChangeState(long requestId,String status,long orderId,OrderStatus orderStatus) {}
    record Locked(TradeRepository.Product product,OrderRepository.Order order) {}
    Locked lockOrder(SessionUser actor,long orderId) {
        if(orderId<=0) throw fail(ErrorCode.INVALID_ARGUMENT);
        access.active(actor);
        // The first lookup is only a lock-order hint, never the authorization decision.
        var hint=orders.find(orderId).orElseThrow(()->fail(ErrorCode.NOT_FOUND));
        var product=trades.lockProduct(hint.productId()).orElseThrow(()->fail(ErrorCode.NOT_FOUND));
        var parties=trades.lockEnabledParticipants(hint.buyerId(),hint.sellerId());
        var order=orders.lock(orderId).orElseThrow(()->fail(ErrorCode.NOT_FOUND));
        if(order.productId()!=product.id() || order.buyerId()!=hint.buyerId() || order.sellerId()!=hint.sellerId()
                || order.sellerId()!=product.sellerId()) throw fail(ErrorCode.STATE_CONFLICT);
        if(actor.id()!=order.buyerId() && actor.id()!=order.sellerId()) throw fail(ErrorCode.FORBIDDEN);
        parties.stream().filter(p->p.id()==actor.id() && p.credentialVersion()==actor.credentialVersion())
            .findFirst().orElseThrow(()->fail(ErrorCode.LOGIN_REQUIRED));
        return new Locked(product,order);
    }
    static void linked(Locked locked) {
        var p=locked.product();
        if(p.deleted() || p.auditStatus()!=AuditStatus.APPROVED || p.tradeStatus()!=ProductTradeStatus.ORDERED
                || !Long.valueOf(locked.order().id()).equals(p.currentOrderId())) throw fail(ErrorCode.STATE_CONFLICT);
    }
    private static void buyer(SessionUser actor,OrderRepository.Order order) {
        if(actor.id()!=order.buyerId()) throw fail(ErrorCode.FORBIDDEN);
    }
    private static void seller(SessionUser actor,OrderRepository.Order order) {
        if(actor.id()!=order.sellerId()) throw fail(ErrorCode.FORBIDDEN);
    }
    static String reason(String value) {
        if(value==null) throw fail(ErrorCode.INVALID_ARGUMENT);
        String text=value.strip();
        if(text.isEmpty() || text.length()>300 || text.codePoints().anyMatch(Character::isISOControl))
            throw fail(ErrorCode.INVALID_ARGUMENT);
        return text;
    }
    private State state(OrderRepository.Order order) {
        return new State(order.id(),order.productId(),order.status());
    }

    @Transactional(rollbackFor=Exception.class)
    public State acceptOrder(SessionUser actor,long orderId) {
        var locked=lockOrder(actor,orderId);var order=locked.order();seller(actor,order);
        if(order.status()==OrderStatus.WAITING_HANDOVER) {linked(locked);return state(order);}
        if(order.status()!=OrderStatus.PENDING_CONFIRMATION) throw fail(ErrorCode.STATE_CONFLICT);
        linked(locked);
        requireOne(orders.transition(orderId,order.status(),OrderStatus.WAITING_HANDOVER));
        requireOne(orders.log(orderId,actor.id(),"ACCEPT_ORDER",order.status(),OrderStatus.WAITING_HANDOVER,null));
        return new State(orderId,order.productId(),OrderStatus.WAITING_HANDOVER);
    }

    @Transactional(rollbackFor=Exception.class)
    public State rejectOrder(SessionUser actor,long orderId,String value) {
        String note=reason(value);var locked=lockOrder(actor,orderId);var order=locked.order();seller(actor,order);
        if(order.status()==OrderStatus.REJECTED) return state(order);
        if(order.status()!=OrderStatus.PENDING_CONFIRMATION) throw fail(ErrorCode.STATE_CONFLICT);
        linked(locked);
        requireOne(trades.releaseOrder(order.productId(),orderId));
        requireOne(orders.transition(orderId,order.status(),OrderStatus.REJECTED));
        orders.voidPending(orderId);
        requireOne(orders.log(orderId,actor.id(),"REJECT_ORDER",order.status(),OrderStatus.REJECTED,note));
        return new State(orderId,order.productId(),OrderStatus.REJECTED);
    }

    @Transactional(rollbackFor=Exception.class)
    public State cancelOrder(SessionUser actor,long orderId,String value) {
        String note=reason(value);var locked=lockOrder(actor,orderId);var order=locked.order();buyer(actor,order);
        if(order.status()==OrderStatus.CANCELLED && orders.actionExists(orderId,actor.id(),"CANCEL_ORDER")) return state(order);
        if(order.status()!=OrderStatus.PENDING_CONFIRMATION) throw fail(ErrorCode.STATE_CONFLICT);
        linked(locked);
        requireOne(trades.releaseOrder(order.productId(),orderId));
        requireOne(orders.transition(orderId,order.status(),OrderStatus.CANCELLED));
        orders.voidPending(orderId);
        requireOne(orders.log(orderId,actor.id(),"CANCEL_ORDER",order.status(),OrderStatus.CANCELLED,note));
        return new State(orderId,order.productId(),OrderStatus.CANCELLED);
    }

    @Transactional(rollbackFor=Exception.class)
    public ChangeState requestCancellation(SessionUser actor,long orderId,String kind,String value) {
        if(!"CANCELLATION".equals(kind)) throw fail(ErrorCode.INVALID_ARGUMENT);
        String note=reason(value);var locked=lockOrder(actor,orderId);var order=locked.order();
        if(order.status()!=OrderStatus.WAITING_HANDOVER) throw fail(ErrorCode.STATE_CONFLICT);
        linked(locked);
        if(orders.hasPendingChange(orderId)) throw fail(ErrorCode.STATE_CONFLICT);
        try {
            long id=orders.insertCancellation(orderId,actor.id(),note);
            requireOne(orders.log(orderId,actor.id(),"REQUEST_CANCELLATION",order.status(),order.status(),note));
            return new ChangeState(id,"PENDING",orderId,order.status());
        } catch(DuplicateKeyException failure) {throw fail(ErrorCode.STATE_CONFLICT);}
    }

    @Transactional(rollbackFor=Exception.class)
    public ChangeState requestAppointment(SessionUser actor,long orderId,Long area,OffsetDateTime time,String value) {
        // Keep pre-building callers and existing appointments compatible.
        return requestAppointment(actor,orderId,area,null,time,value);
    }

    @Transactional(rollbackFor=Exception.class)
    public ChangeState requestAppointment(SessionUser actor,long orderId,Long area,Integer building,OffsetDateTime time,String value) {
        String note=reason(value);
        appointmentBuilding(building);
        LocalDateTime proposed=appointmentTime(area,time);
        var locked=lockOrder(actor,orderId);var order=locked.order();
        if(order.status()!=OrderStatus.WAITING_HANDOVER) throw fail(ErrorCode.STATE_CONFLICT);
        linked(locked);
        if(orders.hasPendingChange(orderId)) throw fail(ErrorCode.STATE_CONFLICT);
        if(!orders.lockEnabledArea(area)) throw fail(ErrorCode.INVALID_ARGUMENT);
        // Validate again after all potentially blocking locks.
        appointmentTime(area,time);
        try {
            long id=orders.insertAppointment(orderId,actor.id(),note,area,building,proposed);
            requireOne(orders.log(orderId,actor.id(),"REQUEST_APPOINTMENT",order.status(),order.status(),note));
            return new ChangeState(id,"PENDING",orderId,order.status());
        } catch(DuplicateKeyException failure) {throw fail(ErrorCode.STATE_CONFLICT);}
    }
    private static LocalDateTime appointmentTime(Long area,OffsetDateTime time) {
        if(area==null || area<=0 || time==null || time.getNano()!=0) throw fail(ErrorCode.INVALID_ARGUMENT);
        LocalDateTime local=time.withOffsetSameInstant(ZoneOffset.ofHours(8)).toLocalDateTime();
        if(!local.isAfter(LocalDateTime.now(ZoneOffset.ofHours(8)))) throw fail(ErrorCode.INVALID_ARGUMENT);
        return local;
    }
    private static void appointmentBuilding(Integer building) {
        if(building!=null && (building<1 || building>15)) throw fail(ErrorCode.INVALID_ARGUMENT);
    }

    @Transactional(rollbackFor=Exception.class)
    public ChangeState respondCancellation(SessionUser actor,long requestId,boolean accept) {
        return respondChange(actor,requestId,accept);
    }

    @Transactional(rollbackFor=Exception.class)
    public ChangeState respondChange(SessionUser actor,long requestId,boolean accept) {
        if(requestId<=0) throw fail(ErrorCode.INVALID_ARGUMENT);
        access.active(actor);
        var hint=orders.findChange(requestId).orElseThrow(()->fail(ErrorCode.NOT_FOUND));
        var locked=lockOrder(actor,hint.orderId());var order=locked.order();
        var change=orders.lockChange(requestId).orElseThrow(()->fail(ErrorCode.NOT_FOUND));
        if(change.orderId()!=order.id()) throw fail(ErrorCode.STATE_CONFLICT);
        if(change.requesterId()==actor.id()) throw fail(ErrorCode.FORBIDDEN);
        boolean cancellation="CANCELLATION".equals(change.kind());
        if(!cancellation && !"APPOINTMENT".equals(change.kind())) throw fail(ErrorCode.INVALID_ARGUMENT);
        String target=accept?"ACCEPTED":"REJECTED";
        if(change.status().equals(target))
            return new ChangeState(requestId,target,order.id(),order.status());
        if(!"PENDING".equals(change.status()) || order.status()!=OrderStatus.WAITING_HANDOVER)
            throw fail(ErrorCode.STATE_CONFLICT);
        linked(locked);
        if(accept && !cancellation) {
            appointmentBuilding(change.proposedBuilding());
            if(!orders.lockEnabledArea(change.proposedAreaId())) throw fail(ErrorCode.INVALID_ARGUMENT);
            var time=appointmentTime(change.proposedAreaId(),change.proposedTime().atOffset(ZoneOffset.ofHours(8)));
            requireOne(orders.appointment(order.id(),change.proposedAreaId(),change.proposedBuilding(),time));
        }
        requireOne(orders.respond(requestId,actor.id(),target));
        OrderStatus result=order.status();
        if(accept && cancellation) {
            requireOne(trades.releaseOrder(order.productId(),order.id()));
            result=OrderStatus.CANCELLED;
            requireOne(orders.transition(order.id(),order.status(),result));
            orders.voidPending(order.id());
        }
        String action=(accept?"ACCEPT_":"REJECT_")+(cancellation?"CANCELLATION":"APPOINTMENT");
        requireOne(orders.log(order.id(),actor.id(),action,
            order.status(),result,change.reason()));
        return new ChangeState(requestId,target,order.id(),result);
    }

    @Transactional(rollbackFor=Exception.class)
    public State completeOrder(SessionUser actor,long orderId) {
        var locked=lockOrder(actor,orderId);var order=locked.order();buyer(actor,order);
        if(order.status()==OrderStatus.COMPLETED) return state(order);
        if(order.status()!=OrderStatus.WAITING_HANDOVER) throw fail(ErrorCode.STATE_CONFLICT);
        linked(locked);
        // The product and order locks + role/state checks precede C's timestamp writer.
        // Preserve its CURRENT_TIMESTAMP(6) and first sold_at semantics.
        requireOne(statistics.markSold(order.productId()));
        requireOne(trades.unlinkSoldOrder(order.productId(),orderId));
        requireOne(orders.transition(orderId,order.status(),OrderStatus.COMPLETED));
        orders.voidPending(orderId);
        requireOne(orders.log(orderId,actor.id(),"COMPLETE_ORDER",order.status(),OrderStatus.COMPLETED,null));
        return new State(orderId,order.productId(),OrderStatus.COMPLETED);
    }

    SessionUser lockAdministrator(SessionUser actor) {
        access.admin(actor);
        var current=trades.lockEnabledParticipants(actor.id(),actor.id()).stream()
            .filter(p->p.credentialVersion()==actor.credentialVersion()).findFirst()
            .orElseThrow(()->fail(ErrorCode.LOGIN_REQUIRED));
        if(current.role()!=com.campus.market.common.status.Role.ADMIN) throw fail(ErrorCode.FORBIDDEN);
        return current;
    }
    public record ModerationState(long productId,AuditStatus auditStatus,ProductTradeStatus tradeStatus,Long closedOrderId) {}

    /** C后台与B测试共用：下架、管理关单、作废变更和两类日志原子提交。 */
    @Transactional(rollbackFor=Exception.class)
    public ModerationState forceOffShelf(SessionUser actor,long productId,String value) {
        String note=reason(value);
        if(productId<=0) throw fail(ErrorCode.INVALID_ARGUMENT);
        access.admin(actor);
        var product=trades.lockProduct(productId).orElseThrow(()->fail(ErrorCode.NOT_FOUND));
        lockAdministrator(actor);requireExisting(product);
        var active=orders.activeForUpdate(productId);
        if(active.size()>1) throw fail(ErrorCode.STATE_CONFLICT);
        OrderRepository.Order order=active.isEmpty()?null:active.getFirst();
        if(order==null && (product.currentOrderId()!=null || product.tradeStatus()==ProductTradeStatus.ORDERED))
            throw fail(ErrorCode.STATE_CONFLICT);
        if(order!=null && (!Long.valueOf(order.id()).equals(product.currentOrderId())
                || product.tradeStatus()!=ProductTradeStatus.ORDERED || order.sellerId()!=product.sellerId()))
            throw fail(ErrorCode.STATE_CONFLICT);
        boolean sold=product.tradeStatus()==ProductTradeStatus.SOLD;
        if(product.auditStatus()==AuditStatus.BLOCKED && order==null)
            return new ModerationState(productId,AuditStatus.BLOCKED,product.tradeStatus(),null);
        Long closed=null;
        if(order!=null) {
            closed=order.id();
            requireOne(orders.transition(order.id(),order.status(),OrderStatus.ADMIN_CLOSED));
            orders.voidPending(order.id());
            requireOne(orders.log(order.id(),actor.id(),"ADMIN_CLOSE_ORDER",order.status(),OrderStatus.ADMIN_CLOSED,note));
        }
        requireOne(moderation.blockProduct(productId,actor.id(),note,sold));
        requireOne(moderation.log(productId,closed,null,actor.id(),"FORCE_OFF_SHELF",note));
        return new ModerationState(productId,AuditStatus.BLOCKED,sold?ProductTradeStatus.SOLD:ProductTradeStatus.OFF_SHELF,closed);
    }

    public record ProductState(long productId,AuditStatus auditStatus,ProductTradeStatus tradeStatus,boolean deleted) {}

    @Transactional(isolation=Isolation.READ_COMMITTED,rollbackFor=Exception.class)
    public ProductState updateProduct(SessionUser actor,long productId,@Valid @NotNull ProductForm form) {
        var product=owned(actor,productId);
        requireExisting(product);
        requireUnoccupied(product);
        if(product.tradeStatus()==ProductTradeStatus.SOLD || product.auditStatus()==AuditStatus.BLOCKED)
            throw fail(ErrorCode.STATE_CONFLICT);
        if(!products.lockEnabledDictionaries(form.getCategoryId(),form.getAreaId()))
            throw fail(ErrorCode.INVALID_ARGUMENT);
        var paths=images.requireSelection(actor,images.selection(form.getImagePath(),form.getImagePaths()),productId);
        access.active(actor);
        requireOne(products.updateContent(productId,form,paths.isEmpty()?null:paths.getFirst()));
        images.synchronize(actor,paths,productId);
        return new ProductState(productId,AuditStatus.PENDING,product.tradeStatus(),false);
    }

    @Transactional(isolation=Isolation.READ_COMMITTED,rollbackFor=Exception.class)
    public ProductState offShelf(SessionUser actor,long productId) {
        var product=owned(actor,productId);
        requireExisting(product);
        requireUnoccupied(product);
        if(product.tradeStatus()==ProductTradeStatus.SOLD || product.auditStatus()==AuditStatus.BLOCKED)
            throw fail(ErrorCode.STATE_CONFLICT);
        if(product.tradeStatus()!=ProductTradeStatus.OFF_SHELF) requireOne(trades.offShelf(productId));
        return new ProductState(productId,product.auditStatus(),ProductTradeStatus.OFF_SHELF,false);
    }

    @Transactional(isolation=Isolation.READ_COMMITTED,rollbackFor=Exception.class)
    public ProductState republish(SessionUser actor,long productId) {
        var product=owned(actor,productId);
        requireExisting(product);
        requireUnoccupied(product);
        if(product.auditStatus()==AuditStatus.BLOCKED || product.tradeStatus()==ProductTradeStatus.SOLD)
            throw fail(ErrorCode.STATE_CONFLICT);
        if(product.tradeStatus()==ProductTradeStatus.ON_SALE && product.auditStatus()==AuditStatus.PENDING)
            return new ProductState(productId,AuditStatus.PENDING,ProductTradeStatus.ON_SALE,false);
        if(product.tradeStatus()!=ProductTradeStatus.OFF_SHELF) throw fail(ErrorCode.STATE_CONFLICT);
        requireOne(trades.republish(productId));
        return new ProductState(productId,AuditStatus.PENDING,ProductTradeStatus.ON_SALE,false);
    }

    @Transactional(isolation=Isolation.READ_COMMITTED,rollbackFor=Exception.class)
    public ProductState deleteProduct(SessionUser actor,long productId) {
        var product=owned(actor,productId);
        // Repeated deletion is successful only after ownership and active-account checks.
        if(!product.deleted()) {
            requireUnoccupied(product);
            requireOne(trades.deleteProduct(productId));
        }
        return new ProductState(productId,product.auditStatus(),
            product.tradeStatus()==ProductTradeStatus.SOLD ? ProductTradeStatus.SOLD : ProductTradeStatus.OFF_SHELF,true);
    }

    private TradeRepository.Product owned(SessionUser actor,long productId) {
        if(productId<=0) throw fail(ErrorCode.INVALID_ARGUMENT);
        access.active(actor);
        var product=trades.lockProduct(productId).orElseThrow(()->fail(ErrorCode.NOT_FOUND));
        var verified=access.active(actor);
        if(product.sellerId()!=verified.id()) throw fail(ErrorCode.FORBIDDEN);
        return product;
    }
    private void requireUnoccupied(TradeRepository.Product product) {
        if(product.currentOrderId()!=null || product.tradeStatus()==ProductTradeStatus.ORDERED
                || trades.hasActiveOrderForUpdate(product.id())) throw fail(ErrorCode.STATE_CONFLICT);
    }
    private static void requireExisting(TradeRepository.Product product) {
        if(product.deleted()) throw fail(ErrorCode.NOT_FOUND);
    }

    private static void requireOne(int affectedRows) {
        if (affectedRows != 1) {
            throw fail(ErrorCode.STATE_CONFLICT);
        }
    }

    private static BusinessException fail(ErrorCode code) {
        return new BusinessException(code);
    }
}
