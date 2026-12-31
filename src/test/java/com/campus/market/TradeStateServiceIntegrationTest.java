package com.campus.market;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.auth.SessionUser;
import com.campus.market.common.exception.BusinessException;
import com.campus.market.common.status.OrderStatus;
import com.campus.market.common.status.Role;
import com.campus.market.module.trade.repository.TradeRepository;
import com.campus.market.module.trade.service.TradeStateService;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:b1_trade_test;"
        + "MODE=MySQL;DATABASE_TO_LOWER=TRUE;"
        + "DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000",
    "market.preview-seed=false"
})
@ActiveProfiles("preview")
class TradeStateServiceIntegrationTest {

    private static final long PRODUCT_ID = 810001L;

    private static final SessionUser SELLER =
        new SessionUser(810001L, "测试卖家", Role.USER);

    private static final SessionUser BUYER =
        new SessionUser(810002L, "测试买家", Role.USER);

    private static final SessionUser OTHER_BUYER =
        new SessionUser(810003L, "另一买家", Role.USER);

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TradeStateService service;

    @MockitoSpyBean
    private TradeRepository repository;

    @BeforeEach
    void prepare() {
        clean();

        jdbc.update("""
                INSERT INTO users
                    (id, account, password_hash, nickname, enabled)
                VALUES
                    (810001, 'b1_seller', 'TEST_ONLY', '测试卖家', TRUE),
                    (810002, 'b1_buyer', 'TEST_ONLY', '测试买家', TRUE),
                    (810003, 'b1_other', 'TEST_ONLY', '另一买家', TRUE)
                """);

        jdbc.update("""
                INSERT INTO products (
                    id, seller_id, title, category_id, area_id,
                    price, description, audit_status, trade_status
                )
                VALUES (
                    ?, ?, 'B1测试教材', 1, 1,
                    20.00, '交易测试专用商品',
                    'APPROVED', 'ON_SALE'
                )
                """, PRODUCT_ID, SELLER.id());
    }

    @AfterEach
    void clean() {
        // 先解除商品与订单的关联，再清理本测试的数据。
        jdbc.update("""
                UPDATE products
                SET current_order_id = NULL
                WHERE id = ?
                """, PRODUCT_ID);

        jdbc.update("""
                DELETE FROM order_action_logs
                WHERE order_id IN (
                    SELECT id FROM orders WHERE product_id = ?
                )
                """, PRODUCT_ID);

        jdbc.update(
            "DELETE FROM orders WHERE product_id = ?",
            PRODUCT_ID);

        jdbc.update(
            "DELETE FROM products WHERE id = ?",
            PRODUCT_ID);

        jdbc.update("""
                DELETE FROM users
                WHERE id IN (810001, 810002, 810003)
                """);
    }

    @Test
    void successfulOrderStoresSnapshotAndLinksProduct() {
        var result = service.createOrder(BUYER, PRODUCT_ID);

        assertThat(result.orderId()).isPositive();
        assertThat(result.productId()).isEqualTo(PRODUCT_ID);
        assertThat(result.status())
            .isEqualTo(OrderStatus.PENDING_CONFIRMATION);

        assertThat(jdbc.queryForObject("""
                SELECT trade_status FROM products WHERE id = ?
                """, String.class, PRODUCT_ID))
            .isEqualTo("ORDERED");

        assertThat(jdbc.queryForObject("""
                SELECT current_order_id FROM products WHERE id = ?
                """, Long.class, PRODUCT_ID))
            .isEqualTo(result.orderId());

        assertThat(jdbc.queryForObject("""
                SELECT buyer_id FROM orders WHERE id = ?
                """, Long.class, result.orderId()))
            .isEqualTo(BUYER.id());

        assertThat(jdbc.queryForObject("""
                SELECT seller_id FROM orders WHERE id = ?
                """, Long.class, result.orderId()))
            .isEqualTo(SELLER.id());

        assertThat(jdbc.queryForObject("""
                SELECT title_snapshot FROM orders WHERE id = ?
                """, String.class, result.orderId()))
            .isEqualTo("B1测试教材");

        assertThat(jdbc.queryForObject("""
                SELECT price_snapshot FROM orders WHERE id = ?
                """, BigDecimal.class, result.orderId()))
            .isEqualByComparingTo("20.00");

        assertThat(jdbc.queryForObject("""
                SELECT status FROM orders WHERE id = ?
                """, String.class, result.orderId()))
            .isEqualTo("PENDING_CONFIRMATION");

        assertThat(orderCount()).isEqualTo(1);
        assertThat(logCount()).isEqualTo(1);

        assertThat(jdbc.queryForObject("""
                SELECT actor_id FROM order_action_logs
                WHERE order_id = ?
                """, Long.class, result.orderId()))
            .isEqualTo(BUYER.id());
    }

    @Test
    void repeatedOrderDoesNotCreateAnotherOrderOrLog() {
        var first = service.createOrder(BUYER, PRODUCT_ID);

        expectBusiness(
            () -> service.createOrder(BUYER, PRODUCT_ID),
            ErrorCode.STATE_CONFLICT);

        assertThat(orderCount()).isEqualTo(1);
        assertThat(logCount()).isEqualTo(1);

        assertThat(jdbc.queryForObject("""
                SELECT current_order_id FROM products WHERE id = ?
                """, Long.class, PRODUCT_ID))
            .isEqualTo(first.orderId());
    }

    @Test
    void missingIdentitySelfPurchaseAndInvalidIdsAreRejected() {
        expectBusiness(
            () -> service.createOrder(null, PRODUCT_ID),
            ErrorCode.LOGIN_REQUIRED);

        expectBusiness(
            () -> service.createOrder(SELLER, PRODUCT_ID),
            ErrorCode.FORBIDDEN);

        expectBusiness(
            () -> service.createOrder(BUYER, 0),
            ErrorCode.INVALID_ARGUMENT);

        expectBusiness(
            () -> service.createOrder(BUYER, 99999999L),
            ErrorCode.NOT_FOUND);

        assertAvailableWithoutOrders();
    }

    @Test
    void productsWithoutApprovalCannotBeOrdered() {
        for (String audit : List.of("PENDING", "REJECTED", "BLOCKED")) {
            jdbc.update("""
                    UPDATE products SET audit_status = ?
                    WHERE id = ?
                    """, audit, PRODUCT_ID);

            expectBusiness(
                () -> service.createOrder(BUYER, PRODUCT_ID),
                ErrorCode.NOT_FOUND);

            assertAvailableWithoutOrders();
        }
    }

    @Test
    void disabledBuyerOrSellerCannotStartTrade() {
        jdbc.update(
            "UPDATE users SET enabled = FALSE WHERE id = ?",
            BUYER.id());

        expectBusiness(
            () -> service.createOrder(BUYER, PRODUCT_ID),
            ErrorCode.LOGIN_REQUIRED);

        jdbc.update(
            "UPDATE users SET enabled = TRUE WHERE id = ?",
            BUYER.id());

        jdbc.update(
            "UPDATE users SET enabled = FALSE WHERE id = ?",
            SELLER.id());

        expectBusiness(
            () -> service.createOrder(BUYER, PRODUCT_ID),
            ErrorCode.STATE_CONFLICT);

        assertAvailableWithoutOrders();
    }

    @Test
    void failureWhenWritingLogRollsBackProductAndOrder() {
        // 模拟最后一步写日志失败，验证此前的写入一起回滚。
        doThrow(new IllegalStateException("B1模拟日志写入失败"))
            .when(repository)
            .appendCreationLog(anyLong(), anyLong());

        assertThatThrownBy(
            () -> service.createOrder(BUYER, PRODUCT_ID))
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("B1模拟日志写入失败");

        assertAvailableWithoutOrders();
    }

    @Test
    void twoBuyersCompetingHaveExactlyOneSuccessfulOrder()
        throws Exception {

        var gate = new CountDownLatch(1);

        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> {
                gate.await();
                return attempt(BUYER);
            });

            var second = pool.submit(() -> {
                gate.await();
                return attempt(OTHER_BUYER);
            });

            gate.countDown();

            var results = List.of(
                first.get(15, TimeUnit.SECONDS),
                second.get(15, TimeUnit.SECONDS));

            assertThat(results).containsExactlyInAnyOrder(
                "SUCCESS", "STATE_CONFLICT");
        }

        assertThat(orderCount()).isEqualTo(1);
        assertThat(logCount()).isEqualTo(1);

        Long orderId = jdbc.queryForObject("""
                SELECT id FROM orders WHERE product_id = ?
                """, Long.class, PRODUCT_ID);

        assertThat(jdbc.queryForObject("""
                SELECT current_order_id FROM products WHERE id = ?
                """, Long.class, PRODUCT_ID))
            .isEqualTo(orderId);
    }

    private String attempt(SessionUser buyer) {
        try {
            service.createOrder(buyer, PRODUCT_ID);
            return "SUCCESS";
        } catch (BusinessException exception) {
            return exception.error().name();
        }
    }

    private void assertAvailableWithoutOrders() {
        assertThat(jdbc.queryForObject("""
                SELECT trade_status FROM products WHERE id = ?
                """, String.class, PRODUCT_ID))
            .isEqualTo("ON_SALE");

        assertThat(jdbc.queryForObject("""
                SELECT current_order_id FROM products WHERE id = ?
                """, Long.class, PRODUCT_ID))
            .isNull();

        assertThat(orderCount()).isZero();
        assertThat(logCount()).isZero();
    }

    private long orderCount() {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM orders WHERE product_id = ?
                """, Long.class, PRODUCT_ID);
    }

    private long logCount() {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM order_action_logs
                WHERE order_id IN (
                    SELECT id FROM orders WHERE product_id = ?
                )
                """, Long.class, PRODUCT_ID);
    }

    private static void expectBusiness(
        Runnable action, ErrorCode expected) {

        assertThatThrownBy(action::run)
            .isInstanceOfSatisfying(
                BusinessException.class,
                exception -> assertThat(exception.error())
                    .isEqualTo(expected));
    }
}
