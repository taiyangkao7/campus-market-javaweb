package com.campus.market;

import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.auth.SessionUser;
import com.campus.market.common.exception.BusinessException;
import com.campus.market.common.status.*;
import com.campus.market.module.trade.repository.*;
import com.campus.market.module.trade.service.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:b456_workflow;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
    "market.preview-seed=false","market.product-images.cleanup-enabled=false"})
@ActiveProfiles("preview")
class TradeCompletionFeaturesIntegrationTest {
    static final SessionUser SELLER=new SessionUser(910001,"卖家",Role.USER),BUYER=new SessionUser(910002,"买家",Role.USER),
        OTHER=new SessionUser(910003,"其他人",Role.USER),ADMIN=new SessionUser(910004,"管理员",Role.ADMIN);
    static final long PRODUCT=910010,AREA=910099;
    @Autowired JdbcTemplate jdbc;@Autowired TradeStateService states;@Autowired OrderContactService contacts;
    @Autowired ReviewService reviews;@Autowired OrderQueryService queries;@Autowired ReviewRepository reviewRows;
    @MockitoSpyBean OrderRepository orders;@MockitoSpyBean TradeModerationRepository moderation;
    @BeforeEach void fixtures() {
        clean();
        jdbc.update("INSERT INTO users(id,account,password_hash,nickname,role,contact) VALUES(910001,'b456_seller','TEST_ONLY','卖家','USER','PRIVATE_SELLER'),(910002,'b456_buyer','TEST_ONLY','买家','USER','PRIVATE_BUYER'),(910003,'b456_other','TEST_ONLY','其他人','USER','PRIVATE_OTHER'),(910004,'b456_admin','TEST_ONLY','管理员','ADMIN','PRIVATE_ADMIN')");
        jdbc.update("INSERT INTO meeting_areas(id,name,enabled) VALUES(910099,'B456交接区',TRUE)");
        jdbc.update("INSERT INTO products(id,seller_id,title,category_id,area_id,price,description,audit_status) VALUES(910010,910001,'B456商品',1,1,18,'合成测试','APPROVED')");
    }
    @AfterEach void clean() {
        reset(orders,moderation);
        jdbc.update("DELETE FROM trade_moderation_logs WHERE product_id=910010");
        jdbc.update("UPDATE products SET current_order_id=NULL WHERE id=910010");
        for(String table:List.of("reviews","order_change_requests","order_action_logs"))
            jdbc.update("DELETE FROM "+table+" WHERE order_id IN(SELECT id FROM orders WHERE product_id=910010)");
        jdbc.update("DELETE FROM orders WHERE product_id=910010");jdbc.update("DELETE FROM products WHERE id=910010");
        jdbc.update("DELETE FROM users WHERE id BETWEEN 910001 AND 910004");jdbc.update("DELETE FROM meeting_areas WHERE id=910099");
    }
    long created() {return states.createOrder(BUYER,PRODUCT).orderId();}
    long waiting() {long id=created();states.acceptOrder(SELLER,id);return id;}
    long completed() {long id=waiting();states.completeOrder(BUYER,id);return id;}
    OffsetDateTime future(int hours) {return OffsetDateTime.now(ZoneOffset.ofHours(8)).plusHours(hours).withNano(0);}
    long number(String sql,Object... args) {return Objects.requireNonNull(jdbc.queryForObject(sql,Long.class,args));}
    String text(String sql,Object... args) {return jdbc.queryForObject(sql,String.class,args);}
    void denied(ErrorCode code,Runnable action) {assertThatThrownBy(action::run).isInstanceOfSatisfying(BusinessException.class,e->assertThat(e.error()).isEqualTo(code));}
    void productState(String state,Long order) {
        assertThat(text("SELECT trade_status FROM products WHERE id=?",PRODUCT)).isEqualTo(state);
        assertThat(jdbc.queryForObject("SELECT current_order_id FROM products WHERE id=?",Long.class,PRODUCT)).isEqualTo(order);
    }
    void booked(long id,OffsetDateTime time) {
        var request=states.requestAppointment(BUYER,id,AREA,time,"初次预约");states.respondChange(SELLER,request.requestId(),true);
    }
    @Test void blockingWithoutAnOrderPersistsReasonAndAdministrator() {
        states.forceOffShelf(ADMIN,PRODUCT,"  违规商品  ");productState("OFF_SHELF",null);
        assertThat(text("SELECT audit_status FROM products WHERE id=?",PRODUCT)).isEqualTo("BLOCKED");
        assertThat(number("SELECT actor_id FROM trade_moderation_logs WHERE product_id=?",PRODUCT)).isEqualTo(ADMIN.id());
        assertThat(text("SELECT reason FROM trade_moderation_logs WHERE product_id=?",PRODUCT)).isEqualTo("违规商品");
        assertThat(number("SELECT COUNT(*) FROM orders WHERE product_id=?",PRODUCT)).isZero();
    }
    @ParameterizedTest @ValueSource(booleans={false,true})
    void blockingClosesBothUnfinishedStages(boolean handover) {
        long id=handover?waiting():created();Long request=null;
        if(handover) request=states.requestAppointment(BUYER,id,AREA,future(1),"预约").requestId();
        var result=states.forceOffShelf(ADMIN,PRODUCT,"违规关闭");assertThat(result.closedOrderId()).isEqualTo(id);
        productState("OFF_SHELF",null);assertThat(text("SELECT status FROM orders WHERE id=?",id)).isEqualTo("ADMIN_CLOSED");
        assertThat(jdbc.queryForObject("SELECT ended_at FROM orders WHERE id=?",java.sql.Timestamp.class,id)).isNotNull();
        if(request!=null) assertThat(text("SELECT status FROM order_change_requests WHERE id=?",request)).isEqualTo("VOIDED");
        assertThat(number("SELECT COUNT(*) FROM order_action_logs WHERE order_id=? AND action='ADMIN_CLOSE_ORDER'",id)).isEqualTo(1);
    }
    @Test void managementCanCloseOrdersForDisabledParticipants() {
        long id=waiting();jdbc.update("UPDATE users SET enabled=FALSE WHERE id=?",BUYER.id());
        states.forceOffShelf(ADMIN,PRODUCT,"停用账号订单处置");
        assertThat(text("SELECT status FROM orders WHERE id=?",id)).isEqualTo("ADMIN_CLOSED");productState("OFF_SHELF",null);
    }
    @Test void repeatedBlockingKeepsTheFirstReasonAndBothLogs() {
        long id=waiting();states.forceOffShelf(ADMIN,PRODUCT,"首次原因");
        var ended=jdbc.queryForObject("SELECT ended_at FROM orders WHERE id=?",java.sql.Timestamp.class,id);
        states.forceOffShelf(ADMIN,PRODUCT,"第二次原因");
        assertThat(number("SELECT COUNT(*) FROM trade_moderation_logs WHERE product_id=?",PRODUCT)).isEqualTo(1);
        assertThat(text("SELECT audit_note FROM products WHERE id=?",PRODUCT)).isEqualTo("首次原因");
        assertThat(jdbc.queryForObject("SELECT ended_at FROM orders WHERE id=?",java.sql.Timestamp.class,id)).isEqualTo(ended);
    }
    @Test void blockingCompletedProductPreservesSoldTimeOrderAndReview() {
        long id=completed();long review=reviews.create(BUYER,id,5,"成交评价").reviewId();
        var sold=jdbc.queryForObject("SELECT sold_at FROM products WHERE id=?",java.sql.Timestamp.class,PRODUCT);
        states.forceOffShelf(ADMIN,PRODUCT,"屏蔽商品");productState("SOLD",null);
        assertThat(text("SELECT status FROM orders WHERE id=?",id)).isEqualTo("COMPLETED");
        assertThat(jdbc.queryForObject("SELECT sold_at FROM products WHERE id=?",java.sql.Timestamp.class,PRODUCT)).isEqualTo(sold);
        assertThat(reviews.evidence(ADMIN,review).content()).isEqualTo("成交评价");
        assertThat(reviews.publicForSeller(SELLER.id(),1).total()).isZero();
    }
    @Test void moderationRequiresCurrentAdministratorAndReason() {
        denied(ErrorCode.FORBIDDEN,()->states.forceOffShelf(BUYER,PRODUCT,"违规"));
        denied(ErrorCode.INVALID_ARGUMENT,()->states.forceOffShelf(ADMIN,PRODUCT," "));
        denied(ErrorCode.INVALID_ARGUMENT,()->states.forceOffShelf(ADMIN,PRODUCT,"a\nb"));
        denied(ErrorCode.NOT_FOUND,()->states.forceOffShelf(ADMIN,999999,"违规"));
        jdbc.update("UPDATE users SET credential_version=1 WHERE id=?",ADMIN.id());
        denied(ErrorCode.LOGIN_REQUIRED,()->states.forceOffShelf(ADMIN,PRODUCT,"违规"));productState("ON_SALE",null);
    }
    @Test void oldCancellationCannotReleaseTheBlockedNewOrder() {
        long first=created();states.cancelOrder(BUYER,first,"取消");long next=created();states.forceOffShelf(ADMIN,PRODUCT,"违规");
        states.cancelOrder(BUYER,first,"重试旧取消");productState("OFF_SHELF",null);
        assertThat(text("SELECT status FROM orders WHERE id=?",next)).isEqualTo("ADMIN_CLOSED");
        denied(ErrorCode.STATE_CONFLICT,()->states.republish(SELLER,PRODUCT));
    }
    @Test void auditFailureRollsBackProductOrderPendingRequestAndBothLogs() {
        long id=waiting();long request=states.requestCancellation(BUYER,id,"CANCELLATION","协商").requestId();
        doThrow(new IllegalStateException("injected audit failure")).when(moderation).log(eq(PRODUCT),eq(id),isNull(),eq(ADMIN.id()),eq("FORCE_OFF_SHELF"),anyString());
        assertThatThrownBy(()->states.forceOffShelf(ADMIN,PRODUCT,"违规")).isInstanceOf(IllegalStateException.class);
        productState("ORDERED",id);assertThat(text("SELECT status FROM orders WHERE id=?",id)).isEqualTo("WAITING_HANDOVER");
        assertThat(text("SELECT status FROM order_change_requests WHERE id=?",request)).isEqualTo("PENDING");
        assertThat(number("SELECT COUNT(*) FROM order_action_logs WHERE order_id=?",id)).isEqualTo(3);
    }
    List<String> race(Runnable first,Runnable second) throws Exception {
        var gate=new CyclicBarrier(2);var pool=Executors.newFixedThreadPool(2);
        try {
            var a=pool.submit(()->{gate.await(5,TimeUnit.SECONDS);return attempt(first);});
            var b=pool.submit(()->{gate.await(5,TimeUnit.SECONDS);return attempt(second);});
            return List.of(a.get(15,TimeUnit.SECONDS),b.get(15,TimeUnit.SECONDS));
        } finally {pool.shutdownNow();assertThat(pool.awaitTermination(10,TimeUnit.SECONDS)).isTrue();}
    }
    String attempt(Runnable action) {try {action.run();return "OK";}catch(BusinessException e){return e.error().name();}}
    @RepeatedTest(3) void completionAndForcedRemovalPreserveOneLegalOutcome() throws Exception {
        long id=waiting();var results=race(()->states.completeOrder(BUYER,id),()->states.forceOffShelf(ADMIN,PRODUCT,"违规"));
        assertThat(results.get(1)).isEqualTo("OK");assertThat(results.getFirst()).isIn("OK","STATE_CONFLICT");
        String status=text("SELECT status FROM orders WHERE id=?",id);assertThat(status).isIn("COMPLETED","ADMIN_CLOSED");
        productState(status.equals("COMPLETED")?"SOLD":"OFF_SHELF",null);
        assertThat(text("SELECT audit_status FROM products WHERE id=?",PRODUCT)).isEqualTo("BLOCKED");
        assertThat(number("SELECT COUNT(*) FROM trade_moderation_logs WHERE product_id=?",PRODUCT)).isEqualTo(1);
    }
    @Test void cancellationAndForcedRemovalNeverReviveTheProduct() throws Exception {
        long id=created();var result=race(()->states.cancelOrder(BUYER,id,"取消"),()->states.forceOffShelf(ADMIN,PRODUCT,"违规"));
        assertThat(result.get(1)).isEqualTo("OK");productState("OFF_SHELF",null);
        assertThat(text("SELECT status FROM orders WHERE id=?",id)).isIn("CANCELLED","ADMIN_CLOSED");
    }
    @Test void contactUsesOnlyTheCounterpartyCurrentProfileDuringHandover() {
        long id=waiting();assertThat(contacts.get(BUYER,id).contact()).isEqualTo("PRIVATE_SELLER");
        assertThat(contacts.get(SELLER,id).contact()).isEqualTo("PRIVATE_BUYER");
        jdbc.update("UPDATE users SET contact='UPDATED_CONTACT' WHERE id=?",SELLER.id());
        assertThat(contacts.get(BUYER,id).contact()).isEqualTo("UPDATED_CONTACT");
        assertThat(queries.detail(BUYER,id).toString()).doesNotContain("PRIVATE_","UPDATED_CONTACT");
    }
    @ParameterizedTest @ValueSource(strings={"PENDING","CANCELLED","REJECTED","COMPLETED","ADMIN_CLOSED"})
    void contactsAreClosedOutsideTheHandoverWhitelist(String phase) {
        long id=created();
        switch(phase) {
            case "CANCELLED" -> states.cancelOrder(BUYER,id,"取消");
            case "REJECTED" -> states.rejectOrder(SELLER,id,"拒绝");
            case "COMPLETED" -> {states.acceptOrder(SELLER,id);states.completeOrder(BUYER,id);}
            case "ADMIN_CLOSED" -> states.forceOffShelf(ADMIN,PRODUCT,"违规");
            default -> {}
        }
        denied(ErrorCode.FORBIDDEN,()->contacts.get(BUYER,id));
    }
    @Test void thirdPartiesAdministratorsAndDisabledAccountsCannotReadContacts() {
        long id=waiting();denied(ErrorCode.FORBIDDEN,()->contacts.get(OTHER,id));denied(ErrorCode.FORBIDDEN,()->contacts.get(ADMIN,id));
        jdbc.update("UPDATE users SET enabled=FALSE WHERE id=?",SELLER.id());denied(ErrorCode.FORBIDDEN,()->contacts.get(BUYER,id));
        jdbc.update("UPDATE users SET enabled=FALSE WHERE id=?",BUYER.id());denied(ErrorCode.LOGIN_REQUIRED,()->contacts.get(BUYER,id));
    }
    @Test void absentContactReturnsNullWithoutFallingBackToAnotherUser() {
        long id=waiting();jdbc.update("UPDATE users SET contact=NULL WHERE id=?",SELLER.id());
        assertThat(contacts.get(BUYER,id).contact()).isNull();
    }
    @Test void initialAppointmentWaitsForTheOtherPartyAndConvertsTimezone() {
        long id=waiting();var time=future(2).withOffsetSameInstant(ZoneOffset.UTC);
        var request=states.requestAppointment(BUYER,id,AREA,time,"约在交接区");
        assertThat(queries.detail(BUYER,id).order().meetingTime()).isNull();
        assertThat(queries.detail(SELLER,id).pendingChange().proposedAreaName()).isEqualTo("B456交接区");
        denied(ErrorCode.FORBIDDEN,()->states.respondChange(BUYER,request.requestId(),true));
        states.respondChange(SELLER,request.requestId(),true);
        assertThat(queries.detail(BUYER,id).order().meetingTime()).isEqualTo(time.withOffsetSameInstant(ZoneOffset.ofHours(8)));
        states.respondChange(SELLER,request.requestId(),true);
        assertThat(number("SELECT COUNT(*) FROM order_action_logs WHERE order_id=? AND action='ACCEPT_APPOINTMENT'",id)).isEqualTo(1);
    }
    @Test void refusingAChangeKeepsThePreviouslyAcceptedAppointment() {
        long id=waiting();var first=future(1);booked(id,first);
        var next=states.requestAppointment(SELLER,id,AREA,future(2),"希望改约");
        assertThat(queries.detail(BUYER,id).order().meetingTime()).isEqualTo(first);
        states.respondChange(BUYER,next.requestId(),false);
        assertThat(queries.detail(SELLER,id).order().meetingTime()).isEqualTo(first);
        assertThat(queries.detail(BUYER,id).pendingChange()).isNull();
    }
    @Test void pendingAppointmentAndCancellationShareOneSlot() {
        long id=waiting();states.requestAppointment(BUYER,id,AREA,future(1),"预约");
        denied(ErrorCode.STATE_CONFLICT,()->states.requestCancellation(SELLER,id,"CANCELLATION","取消"));
        denied(ErrorCode.STATE_CONFLICT,()->states.requestAppointment(SELLER,id,AREA,future(2),"改约"));
        denied(ErrorCode.FORBIDDEN,()->states.requestAppointment(OTHER,id,AREA,future(1),"越权"));
    }
    @Test void invalidAreaPastTimeAndMissingValuesCannotCreateAppointments() {
        long id=waiting();
        denied(ErrorCode.INVALID_ARGUMENT,()->states.requestAppointment(BUYER,id,null,future(1),"预约"));
        denied(ErrorCode.INVALID_ARGUMENT,()->states.requestAppointment(BUYER,id,AREA,null,"预约"));
        denied(ErrorCode.INVALID_ARGUMENT,()->states.requestAppointment(BUYER,id,AREA,future(-1),"预约"));
        denied(ErrorCode.INVALID_ARGUMENT,()->states.requestAppointment(BUYER,id,999999L,future(1),"预约"));
        jdbc.update("UPDATE meeting_areas SET enabled=FALSE WHERE id=?",AREA);
        denied(ErrorCode.INVALID_ARGUMENT,()->states.requestAppointment(BUYER,id,AREA,future(1),"预约"));
        assertThat(number("SELECT COUNT(*) FROM order_change_requests WHERE order_id=?",id)).isZero();
    }
    @ParameterizedTest @ValueSource(booleans={false,true})
    void acceptedAppointmentsRecheckExpiredTimeOrDisabledArea(boolean expired) {
        long id=waiting();booked(id,future(1));var previous=queries.detail(BUYER,id).order().meetingTime();
        long request=states.requestAppointment(BUYER,id,AREA,future(2),"调整预约").requestId();
        if(expired) jdbc.update("UPDATE order_change_requests SET proposed_time='2020-01-01 12:00:00' WHERE id=?",request);
        else jdbc.update("UPDATE meeting_areas SET enabled=FALSE WHERE id=?",AREA);
        denied(ErrorCode.INVALID_ARGUMENT,()->states.respondChange(SELLER,request,true));
        assertThat(queries.detail(BUYER,id).order().meetingTime()).isEqualTo(previous);
        assertThat(text("SELECT status FROM order_change_requests WHERE id=?",request)).isEqualTo("PENDING");
        states.respondChange(SELLER,request,false);
    }
    @Test void terminalOrdersVoidPendingAppointmentsAndRejectNewOnes() {
        long id=waiting();long request=states.requestAppointment(BUYER,id,AREA,future(1),"预约").requestId();
        states.completeOrder(BUYER,id);
        assertThat(text("SELECT status FROM order_change_requests WHERE id=?",request)).isEqualTo("VOIDED");
        denied(ErrorCode.STATE_CONFLICT,()->states.respondChange(SELLER,request,true));
        denied(ErrorCode.STATE_CONFLICT,()->states.requestAppointment(BUYER,id,AREA,future(1),"预约"));
    }
    @Test void appointmentConfirmationLogFailureRollsBackTheNewMeetingAndResponse() {
        long id=waiting();booked(id,future(1));var previous=queries.detail(BUYER,id).order().meetingTime();
        long request=states.requestAppointment(BUYER,id,AREA,future(2),"改约").requestId();
        doThrow(new IllegalStateException("injected log failure")).when(orders).log(eq(id),eq(SELLER.id()),eq("ACCEPT_APPOINTMENT"),any(),any(),anyString());
        assertThatThrownBy(()->states.respondChange(SELLER,request,true)).isInstanceOf(IllegalStateException.class);
        assertThat(queries.detail(BUYER,id).order().meetingTime()).isEqualTo(previous);
        assertThat(text("SELECT status FROM order_change_requests WHERE id=?",request)).isEqualTo("PENDING");
    }
    @ParameterizedTest @ValueSource(ints={1,15})
    void appointmentBuildingTakesEffectOnlyAfterTheOtherPartyAccepts(int building) {
        long id=waiting();var time=future(2);
        var request=states.requestAppointment(BUYER,id,AREA,building,time,"楼栋预约");
        assertThat(queries.detail(BUYER,id).order().meetingBuilding()).isNull();
        assertThat(queries.detail(SELLER,id).pendingChange().proposedBuilding()).isEqualTo(building);
        denied(ErrorCode.FORBIDDEN,()->states.respondChange(BUYER,request.requestId(),true));
        states.respondChange(SELLER,request.requestId(),true);
        for(var actor:List.of(BUYER,SELLER)) {
            assertThat(queries.detail(actor,id).order().meetingBuilding()).isEqualTo(building);
            assertThat(queries.detail(actor,id).order().meetingTime()).isEqualTo(time);
            assertThat(queries.detail(actor,id).pendingChange()).isNull();
        }
    }
    @Test void rejectingBuildingChangeKeepsOldMeetingAndAcceptingTheNextChangeReplacesIt() {
        long id=waiting();var first=future(1);
        var initial=states.requestAppointment(BUYER,id,AREA,1,first,"原预约");
        states.respondChange(SELLER,initial.requestId(),true);
        var change=states.requestAppointment(SELLER,id,AREA,15,future(2),"改到15栋");
        assertThat(queries.detail(BUYER,id).order().meetingBuilding()).isEqualTo(1);
        assertThat(queries.detail(BUYER,id).pendingChange().proposedBuilding()).isEqualTo(15);
        states.respondChange(BUYER,change.requestId(),false);
        assertThat(queries.detail(SELLER,id).order().meetingBuilding()).isEqualTo(1);
        assertThat(queries.detail(SELLER,id).order().meetingTime()).isEqualTo(first);
        var accepted=states.requestAppointment(SELLER,id,AREA,2,future(3),"改到2栋");
        states.respondChange(BUYER,accepted.requestId(),true);
        assertThat(queries.detail(BUYER,id).order().meetingBuilding()).isEqualTo(2);
    }
    @ParameterizedTest @ValueSource(ints={0,16})
    void outOfRangeBuildingsCannotCreateRequests(int building) {
        long id=waiting();
        denied(ErrorCode.INVALID_ARGUMENT,()->states.requestAppointment(BUYER,id,AREA,building,future(1),"预约"));
        assertThat(number("SELECT COUNT(*) FROM order_change_requests WHERE order_id=?",id)).isZero();
    }
    @Test void failedBuildingConfirmationRollsBackBuildingTimeAndRequestTogether() {
        long id=waiting();var first=future(1);
        var initial=states.requestAppointment(BUYER,id,AREA,1,first,"初次预约");
        states.respondChange(SELLER,initial.requestId(),true);
        var next=states.requestAppointment(BUYER,id,AREA,15,future(2),"改约");
        doThrow(new IllegalStateException("injected log failure")).when(orders).log(eq(id),eq(SELLER.id()),eq("ACCEPT_APPOINTMENT"),any(),any(),anyString());
        assertThatThrownBy(()->states.respondChange(SELLER,next.requestId(),true)).isInstanceOf(IllegalStateException.class);
        assertThat(queries.detail(BUYER,id).order().meetingBuilding()).isEqualTo(1);
        assertThat(queries.detail(BUYER,id).order().meetingTime()).isEqualTo(first);
        assertThat(queries.detail(SELLER,id).pendingChange().proposedBuilding()).isEqualTo(15);
    }
    @Test void onlyCompletedBuyersCanReviewAndScoresAndTextAreValidated() {
        long id=created();denied(ErrorCode.STATE_CONFLICT,()->reviews.create(BUYER,id,5,"评价"));
        states.acceptOrder(SELLER,id);denied(ErrorCode.STATE_CONFLICT,()->reviews.create(BUYER,id,5,"评价"));
        states.completeOrder(BUYER,id);
        denied(ErrorCode.FORBIDDEN,()->reviews.create(SELLER,id,5,"评价"));denied(ErrorCode.FORBIDDEN,()->reviews.create(OTHER,id,5,"评价"));
        for(Integer score:new Integer[]{null,0,6}) denied(ErrorCode.INVALID_ARGUMENT,()->reviews.create(BUYER,id,score,"评价"));
        for(String value:List.of(" ","a\nb","字".repeat(301))) denied(ErrorCode.INVALID_ARGUMENT,()->reviews.create(BUYER,id,5,value));
        reviews.create(BUYER,id,1,"  一般  ");assertThat(reviewRows.forOrder(id).content()).isEqualTo("一般");
        denied(ErrorCode.STATE_CONFLICT,()->reviews.create(BUYER,id,5,"重复"));
    }
    @Test void simultaneousReviewsProduceOneReviewAndOneLog() throws Exception {
        long id=completed();var results=race(()->reviews.create(BUYER,id,5,"第一次"),()->reviews.create(BUYER,id,4,"第二次"));
        assertThat(results).containsExactlyInAnyOrder("OK","STATE_CONFLICT");
        assertThat(number("SELECT COUNT(*) FROM reviews WHERE order_id=?",id)).isEqualTo(1);
        assertThat(number("SELECT COUNT(*) FROM order_action_logs WHERE order_id=? AND action='CREATE_REVIEW'",id)).isEqualTo(1);
    }
    @Test void hiddenReviewsKeepAdminEvidenceButDisappearFromPublicAndOwnText() {
        long id=completed();long review=reviews.create(BUYER,id,5,"HIDDEN_PRIVATE_TEXT").reviewId();
        assertThat(reviews.publicForSeller(SELLER.id(),1).total()).isEqualTo(1);
        reviews.hide(ADMIN,review,"不当内容");reviews.hide(ADMIN,review,"重复屏蔽");
        assertThat(reviews.publicForSeller(SELLER.id(),1).total()).isZero();
        assertThat(reviews.mine(BUYER,1).items().getFirst().content()).isNull();
        assertThat(reviewRows.forOrder(id).content()).isNull();
        assertThat(reviews.evidence(ADMIN,review).content()).isEqualTo("HIDDEN_PRIVATE_TEXT");
        assertThat(reviews.evidence(ADMIN,review).hiddenReason()).isEqualTo("不当内容");
        assertThat(number("SELECT COUNT(*) FROM trade_moderation_logs WHERE review_id=?",review)).isEqualTo(1);
        productState("SOLD",null);assertThat(text("SELECT status FROM orders WHERE id=?",id)).isEqualTo("COMPLETED");
        denied(ErrorCode.FORBIDDEN,()->reviews.evidence(BUYER,review));denied(ErrorCode.FORBIDDEN,()->reviews.hide(BUYER,review,"伪造"));
    }
    @Test void reviewLogFailureDoesNotLeaveAPartialReview() {
        long id=completed();doThrow(new IllegalStateException("injected review log")).when(orders)
            .log(eq(id),eq(BUYER.id()),eq("CREATE_REVIEW"),any(),any(),isNull());
        assertThatThrownBy(()->reviews.create(BUYER,id,5,"测试")).isInstanceOf(IllegalStateException.class);
        assertThat(reviewRows.forOrder(id)).isNull();productState("SOLD",null);
    }
    @Test void failedModerationAuditDoesNotHideReviewOrLoseEvidence() {
        long id=completed();long review=reviews.create(BUYER,id,5,"原文").reviewId();
        doThrow(new IllegalStateException("injected hide audit")).when(moderation)
            .log(eq(PRODUCT),eq(id),eq(review),eq(ADMIN.id()),eq("HIDE_REVIEW"),anyString());
        assertThatThrownBy(()->reviews.hide(ADMIN,review,"不当")).isInstanceOf(IllegalStateException.class);
        assertThat(reviews.evidence(ADMIN,review).hidden()).isFalse();assertThat(reviews.evidence(ADMIN,review).hiddenBy()).isNull();
        assertThat(reviews.publicForSeller(SELLER.id(),1).total()).isEqualTo(1);
    }
}
