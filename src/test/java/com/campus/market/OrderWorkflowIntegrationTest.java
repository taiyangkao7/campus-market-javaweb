package com.campus.market;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.auth.SessionUser;
import com.campus.market.common.exception.BusinessException;
import com.campus.market.common.status.*;
import com.campus.market.module.trade.repository.OrderRepository;
import com.campus.market.module.trade.service.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:b3_workflow;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
    "market.preview-seed=false","market.product-images.cleanup-enabled=false"})
@ActiveProfiles("preview")
class OrderWorkflowIntegrationTest {
    static final SessionUser SELLER=new SessionUser(880001,"卖家",Role.USER),
        BUYER=new SessionUser(880002,"买家",Role.USER),OTHER=new SessionUser(880003,"其他人",Role.USER),
        ADMIN=new SessionUser(880004,"管理员",Role.ADMIN);
    static final long PRODUCT=880010;
    @Autowired JdbcTemplate jdbc;
    @Autowired TradeStateService states;
    @Autowired OrderQueryService queries;
    @MockitoSpyBean OrderRepository repository;
    @BeforeEach void fixtures() {
        reset(repository);clean();
        jdbc.update("""
            INSERT INTO users(id,account,password_hash,nickname,role,contact) VALUES
            (880001,'b3_seller','TEST_ONLY','卖家','USER','PRIVATE_SELLER'),
            (880002,'b3_buyer','TEST_ONLY','买家','USER','PRIVATE_BUYER'),
            (880003,'b3_other','TEST_ONLY','其他人','USER','PRIVATE_OTHER'),
            (880004,'b3_admin','TEST_ONLY','管理员','ADMIN','PRIVATE_ADMIN')
            """);
        product(PRODUCT);
    }
    void product(long id) {
        jdbc.update("""
            INSERT INTO products(id,seller_id,title,category_id,area_id,price,description,audit_status,trade_status)
            VALUES(?,880001,'B3真实商品',1,1,12.50,'流程测试','APPROVED','ON_SALE')
            """,id);
    }
    @AfterEach void clean() {
        reset(repository);
        jdbc.update("DELETE FROM statistics_reset WHERE reset_by=880004");
        jdbc.update("UPDATE products SET current_order_id=NULL WHERE id BETWEEN 880010 AND 880029");
        for(String table:List.of("reviews","order_change_requests","order_action_logs"))
            jdbc.update("DELETE FROM "+table+" WHERE order_id IN(SELECT id FROM orders WHERE product_id BETWEEN 880010 AND 880029)");
        jdbc.update("DELETE FROM orders WHERE product_id BETWEEN 880010 AND 880029");
        jdbc.update("DELETE FROM products WHERE id BETWEEN 880010 AND 880029");
        jdbc.update("DELETE FROM users WHERE id BETWEEN 880001 AND 880004");
    }
    long create() {return states.createOrder(BUYER,PRODUCT).orderId();}
    long waiting() {long id=create();states.acceptOrder(SELLER,id);return id;}
    long number(String sql,Object... args) {return Objects.requireNonNull(jdbc.queryForObject(sql,Long.class,args));}
    String text(String sql,Object... args) {return jdbc.queryForObject(sql,String.class,args);}
    void denied(ErrorCode code,Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(BusinessException.class,e->assertThat(e.error()).isEqualTo(code));
    }
    void productState(String trade,Long current) {
        assertThat(text("SELECT trade_status FROM products WHERE id=?",PRODUCT)).isEqualTo(trade);
        assertThat(jdbc.queryForObject("SELECT current_order_id FROM products WHERE id=?",Long.class,PRODUCT)).isEqualTo(current);
    }
    @Test void acceptAndCompleteAreAtomicAndIdempotent() {
        long id=create();states.acceptOrder(SELLER,id);states.acceptOrder(SELLER,id);
        assertThat(states.completeOrder(BUYER,id).status()).isEqualTo(OrderStatus.COMPLETED);
        var sold=jdbc.queryForObject("SELECT sold_at FROM products WHERE id=?",java.sql.Timestamp.class,PRODUCT);
        var ended=jdbc.queryForObject("SELECT completed_at FROM orders WHERE id=?",java.sql.Timestamp.class,id);
        states.completeOrder(BUYER,id);
        assertThat(jdbc.queryForObject("SELECT sold_at FROM products WHERE id=?",java.sql.Timestamp.class,PRODUCT)).isEqualTo(sold);
        assertThat(jdbc.queryForObject("SELECT completed_at FROM orders WHERE id=?",java.sql.Timestamp.class,id)).isEqualTo(ended);
        assertThat(sold).isNotNull();assertThat(ended).isNotNull();
        assertThat(number("SELECT COUNT(*) FROM order_action_logs WHERE order_id=?",id)).isEqualTo(3);
        productState("SOLD",null);
    }
    @Test void rejectThenAnOldRetryCannotReleaseANewOrder() {
        long id=create();states.rejectOrder(SELLER,id,"暂不出售");
        long next=states.createOrder(OTHER,PRODUCT).orderId();
        states.rejectOrder(SELLER,id,"重复理由不会覆盖");productState("ORDERED",next);
        assertThat(number("SELECT COUNT(*) FROM order_action_logs WHERE order_id=?",id)).isEqualTo(2);
        assertThat(text("SELECT reason FROM order_action_logs WHERE order_id=? AND action='REJECT_ORDER'",id)).isEqualTo("暂不出售");
    }
    @Test void cancelThenAnOldRetryCannotReleaseANewOrder() {
        long id=create();states.cancelOrder(BUYER,id,"不需要了");
        long next=states.createOrder(OTHER,PRODUCT).orderId();
        states.cancelOrder(BUYER,id,"重复");productState("ORDERED",next);
        assertThat(number("SELECT COUNT(*) FROM order_action_logs WHERE order_id=?",id)).isEqualTo(2);
    }
    @Test void onlyTheCorrectPartyCanApplyEachTransition() {
        long id=create();
        denied(ErrorCode.FORBIDDEN,()->states.acceptOrder(BUYER,id));
        denied(ErrorCode.FORBIDDEN,()->states.rejectOrder(BUYER,id,"拒绝"));
        denied(ErrorCode.FORBIDDEN,()->states.cancelOrder(SELLER,id,"取消"));
        denied(ErrorCode.FORBIDDEN,()->states.completeOrder(OTHER,id));
        denied(ErrorCode.FORBIDDEN,()->states.completeOrder(ADMIN,id));
        denied(ErrorCode.STATE_CONFLICT,()->states.completeOrder(BUYER,id));
        states.acceptOrder(SELLER,id);
        denied(ErrorCode.FORBIDDEN,()->states.completeOrder(SELLER,id));
        denied(ErrorCode.STATE_CONFLICT,()->states.cancelOrder(BUYER,id,"不能单方取消"));
        productState("ORDERED",id);
    }
    @Test void sellerMayRequestCancellationButOnlyBuyerCanConfirm() {
        long id=waiting();var change=states.requestCancellation(SELLER,id,"CANCELLATION","协商取消");
        productState("ORDERED",id);
        denied(ErrorCode.FORBIDDEN,()->states.respondCancellation(SELLER,change.requestId(),true));
        denied(ErrorCode.FORBIDDEN,()->states.respondCancellation(OTHER,change.requestId(),true));
        assertThat(states.respondCancellation(BUYER,change.requestId(),true).orderStatus()).isEqualTo(OrderStatus.CANCELLED);
        productState("ON_SALE",null);
        long next=states.createOrder(OTHER,PRODUCT).orderId();
        states.respondCancellation(BUYER,change.requestId(),true);productState("ORDERED",next);
        assertThat(number("SELECT COUNT(*) FROM order_action_logs WHERE order_id=?",id)).isEqualTo(4);
    }
    @Test void rejectingCancellationKeepsOrderAndAllowsANewRequest() {
        long id=waiting();var change=states.requestCancellation(BUYER,id,"CANCELLATION","取消");
        states.respondCancellation(SELLER,change.requestId(),false);
        states.respondCancellation(SELLER,change.requestId(),false);productState("ORDERED",id);
        assertThat(text("SELECT status FROM orders WHERE id=?",id)).isEqualTo("WAITING_HANDOVER");
        denied(ErrorCode.STATE_CONFLICT,()->states.respondCancellation(SELLER,change.requestId(),true));
        assertThat(states.requestCancellation(SELLER,id,"CANCELLATION","重新协商").requestId()).isNotEqualTo(change.requestId());
    }
    @Test void onlyOnePendingChangeAndOnlyHandoverAllowsARequest() {
        long id=create();
        denied(ErrorCode.STATE_CONFLICT,()->states.requestCancellation(BUYER,id,"CANCELLATION","取消"));
        states.acceptOrder(SELLER,id);states.requestCancellation(BUYER,id,"CANCELLATION","取消");
        denied(ErrorCode.STATE_CONFLICT,()->states.requestCancellation(SELLER,id,"CANCELLATION","另一申请"));
        denied(ErrorCode.INVALID_ARGUMENT,()->states.requestCancellation(BUYER,id,"APPOINTMENT","本轮尚未提供预约"));
    }
    @Test void completionVoidsPendingChangesAndCannotBecomeCancellation() {
        long id=waiting();var change=states.requestCancellation(SELLER,id,"CANCELLATION","取消");
        states.completeOrder(BUYER,id);
        assertThat(text("SELECT status FROM order_change_requests WHERE id=?",change.requestId())).isEqualTo("VOIDED");
        denied(ErrorCode.STATE_CONFLICT,()->states.respondCancellation(BUYER,change.requestId(),true));
        denied(ErrorCode.STATE_CONFLICT,()->states.cancelOrder(BUYER,id,"取消"));
        denied(ErrorCode.STATE_CONFLICT,()->states.acceptOrder(SELLER,id));productState("SOLD",null);
    }
    @Test void reasonsAreValidatedOnServiceCallsToo() {
        long id=create();
        for(String reason:new String[]{""," ","x".repeat(301),"reason\ncontrol"}) {
            denied(ErrorCode.INVALID_ARGUMENT,()->states.cancelOrder(BUYER,id,reason));
            denied(ErrorCode.INVALID_ARGUMENT,()->states.rejectOrder(SELLER,id,reason));
        }
        denied(ErrorCode.INVALID_ARGUMENT,()->states.cancelOrder(BUYER,id,null));productState("ORDERED",id);
    }
    @Test void blockedProductCannotBeRestoredOrCompleted() {
        long id=create();jdbc.update("UPDATE products SET audit_status='BLOCKED' WHERE id=?",PRODUCT);
        denied(ErrorCode.STATE_CONFLICT,()->states.cancelOrder(BUYER,id,"取消"));
        denied(ErrorCode.STATE_CONFLICT,()->states.rejectOrder(SELLER,id,"拒绝"));
        assertThat(text("SELECT status FROM orders WHERE id=?",id)).isEqualTo("PENDING_CONFIRMATION");
        jdbc.update("UPDATE products SET audit_status='APPROVED' WHERE id=?",PRODUCT);states.acceptOrder(SELLER,id);
        jdbc.update("UPDATE products SET trade_status='OFF_SHELF' WHERE id=?",PRODUCT);
        denied(ErrorCode.STATE_CONFLICT,()->states.completeOrder(BUYER,id));
        assertThat(jdbc.queryForObject("SELECT sold_at FROM products WHERE id=?",java.sql.Timestamp.class,PRODUCT)).isNull();
    }
    @Test void activeOrderBlocksOwnerEditsDownAndDelete() {
        create();
        denied(ErrorCode.STATE_CONFLICT,()->states.offShelf(SELLER,PRODUCT));
        denied(ErrorCode.STATE_CONFLICT,()->states.deleteProduct(SELLER,PRODUCT));
        denied(ErrorCode.STATE_CONFLICT,()->states.republish(SELLER,PRODUCT));
    }
    @Test void privateQueriesUseParticipationAndKeepSnapshots() {
        long id=create();jdbc.update("UPDATE products SET title='后台改名',price=99 WHERE id=?",PRODUCT);
        var detail=queries.detail(BUYER,id);
        assertThat(detail.order().titleSnapshot()).isEqualTo("B3真实商品");
        assertThat(detail.order().priceSnapshot()).isEqualByComparingTo("12.50");
        assertThat(queries.mine(BUYER,1,null).total()).isEqualTo(1);
        assertThat(queries.mine(SELLER,1,OrderStatus.PENDING_CONFIRMATION).total()).isEqualTo(1);
        assertThat(queries.mine(OTHER,1,null).total()).isZero();
        denied(ErrorCode.FORBIDDEN,()->queries.detail(OTHER,id));
        denied(ErrorCode.NOT_FOUND,()->queries.detail(BUYER,999999999));
        denied(ErrorCode.INVALID_ARGUMENT,()->queries.detail(BUYER,0));
    }
    @Test void staleOrDisabledActorsCannotChangeOrders() {
        long id=waiting();jdbc.update("UPDATE users SET credential_version=1 WHERE id=?",BUYER.id());
        denied(ErrorCode.LOGIN_REQUIRED,()->states.completeOrder(BUYER,id));
        jdbc.update("UPDATE users SET credential_version=0,enabled=FALSE WHERE id=?",BUYER.id());
        denied(ErrorCode.LOGIN_REQUIRED,()->states.completeOrder(BUYER,id));productState("ORDERED",id);
    }
    @Test void completionFailureRollsBackSaleOrderAndPendingRequest() {
        long id=waiting();var change=states.requestCancellation(SELLER,id,"CANCELLATION","取消");
        doThrow(new IllegalStateException("Injected log failure")).when(repository)
            .log(eq(id),eq(BUYER.id()),eq("COMPLETE_ORDER"),any(),any(),isNull());
        assertThatThrownBy(()->states.completeOrder(BUYER,id)).isInstanceOf(IllegalStateException.class);
        productState("ORDERED",id);
        assertThat(jdbc.queryForObject("SELECT sold_at FROM products WHERE id=?",java.sql.Timestamp.class,PRODUCT)).isNull();
        assertThat(text("SELECT status FROM orders WHERE id=?",id)).isEqualTo("WAITING_HANDOVER");
        assertThat(text("SELECT status FROM order_change_requests WHERE id=?",change.requestId())).isEqualTo("PENDING");
        assertThat(number("SELECT COUNT(*) FROM order_action_logs WHERE order_id=?",id)).isEqualTo(3);
    }
    @Test void rejectingFailureCannotLeaveAnUnlockedProduct() {
        long id=create();
        doThrow(new IllegalStateException("Injected log failure")).when(repository)
            .log(eq(id),eq(SELLER.id()),eq("REJECT_ORDER"),any(),any(),anyString());
        assertThatThrownBy(()->states.rejectOrder(SELLER,id,"拒绝")).isInstanceOf(IllegalStateException.class);
        productState("ORDERED",id);assertThat(text("SELECT status FROM orders WHERE id=?",id)).isEqualTo("PENDING_CONFIRMATION");
    }
    @Test void requestFailureCannotLeaveAPendingRecord() {
        long id=waiting();
        doThrow(new IllegalStateException("Injected log failure")).when(repository)
            .log(eq(id),eq(BUYER.id()),eq("REQUEST_CANCELLATION"),any(),any(),anyString());
        assertThatThrownBy(()->states.requestCancellation(BUYER,id,"CANCELLATION","取消")).isInstanceOf(IllegalStateException.class);
        assertThat(number("SELECT COUNT(*) FROM order_change_requests WHERE order_id=?",id)).isZero();
    }
    List<String> race(Callable<String> left,Callable<String> right) throws Exception {
        var gate=new CyclicBarrier(2);var pool=Executors.newFixedThreadPool(2);
        try {
            var first=pool.submit(()->{gate.await(5,TimeUnit.SECONDS);return left.call();});
            var second=pool.submit(()->{gate.await(5,TimeUnit.SECONDS);return right.call();});
            return List.of(first.get(10,TimeUnit.SECONDS),second.get(10,TimeUnit.SECONDS));
        } finally {pool.shutdownNow();assertThat(pool.awaitTermination(10,TimeUnit.SECONDS)).isTrue();}
    }
    String attempt(Runnable action) {
        try {action.run();return "OK";} catch(BusinessException failure) {return failure.error().name();}
    }
    @Test void simultaneousBuyersCreateExactlyOneActiveOrder() throws Exception {
        var outcomes=race(()->attempt(()->states.createOrder(BUYER,PRODUCT)),()->attempt(()->states.createOrder(OTHER,PRODUCT)));
        assertThat(outcomes).containsExactlyInAnyOrder("OK","STATE_CONFLICT");
        assertThat(number("SELECT COUNT(*) FROM orders WHERE product_id=? AND status='PENDING_CONFIRMATION'",PRODUCT)).isEqualTo(1);
        assertThat(number("SELECT COUNT(*) FROM order_action_logs WHERE actor_id IN(880002,880003)")).isEqualTo(1);
    }
    @Test void completionAndCancellationConfirmationHaveOneConsistentWinner() throws Exception {
        long id=waiting();var change=states.requestCancellation(BUYER,id,"CANCELLATION","协商取消");
        var outcomes=race(()->attempt(()->states.completeOrder(BUYER,id)),
            ()->attempt(()->states.respondCancellation(SELLER,change.requestId(),true)));
        assertThat(outcomes).containsExactlyInAnyOrder("OK","STATE_CONFLICT");
        String status=text("SELECT status FROM orders WHERE id=?",id);assertThat(status).isIn("COMPLETED","CANCELLED");
        productState(status.equals("COMPLETED")?"SOLD":"ON_SALE",null);
        assertThat(text("SELECT status FROM order_change_requests WHERE id=?",change.requestId())).isEqualTo(status.equals("COMPLETED")?"VOIDED":"ACCEPTED");
        assertThat(number("SELECT COUNT(*) FROM order_action_logs WHERE order_id=?",id)).isEqualTo(4);
    }
}
