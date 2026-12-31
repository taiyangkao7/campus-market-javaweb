package com.campus.market;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.auth.SessionKeys;
import com.campus.market.common.auth.SessionUser;
import com.campus.market.common.exception.BusinessException;
import com.campus.market.common.status.Role;
import com.campus.market.module.audit.service.ProductAuditService;
import com.campus.market.module.trade.service.TradeStateService;
import java.time.OffsetDateTime;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 成员C T4：强制下架（入口显著、非管理员弹权限不足、订单关闭留痕）。 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:force_off_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("preview")
class ForceOffIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ProductAuditService audits;
    @Autowired TradeStateService states;

    @BeforeEach
    void seed() {
        jdbc.update("DELETE FROM trade_moderation_logs");
        jdbc.update("DELETE FROM order_action_logs");
        jdbc.update("DELETE FROM order_change_requests");
        jdbc.update("UPDATE products SET current_order_id = NULL");
        jdbc.update("DELETE FROM orders");
        jdbc.update("DELETE FROM product_reports");
        jdbc.update("DELETE FROM product_image_uploads");
        jdbc.update("DELETE FROM product_messages");
        jdbc.update("DELETE FROM favorites");
        jdbc.update("DELETE FROM statistics_reset");
        jdbc.update("DELETE FROM announcements");
        jdbc.update("DELETE FROM products");
        jdbc.update("DELETE FROM users");
        jdbc.update("DELETE FROM categories WHERE id >= 900");
        jdbc.update("DELETE FROM meeting_areas WHERE id >= 900");
        jdbc.update("INSERT INTO categories (id, name, enabled) VALUES (901, '下架测试分类', TRUE)");
        jdbc.update("INSERT INTO meeting_areas (id, name, enabled) VALUES (911, '下架测试区域', TRUE)");
        jdbc.update("INSERT INTO users (id, account, password_hash, nickname, role, enabled) VALUES "
                + "(2, 'blockadmin', 'x', '管理员', 'ADMIN', TRUE), "
                + "(3, 'blockbuyer', 'x', '买家', 'USER', TRUE), "
                + "(4, 'blockseller', 'x', '卖家', 'USER', TRUE)");
        jdbc.update("INSERT INTO products (id, seller_id, title, category_id, area_id, price, description, audit_status, trade_status) "
                + "VALUES (601, 4, '被下架商品', 901, 911, 12.00, '描述', 'APPROVED', 'ON_SALE')");
    }

    MockHttpSession session(long id, Role role) {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(SessionKeys.CURRENT_USER, new SessionUser(id, "nick", role));
        return session;
    }

    void activeOrder(long orderId) {
        jdbc.update("INSERT INTO orders (id, product_id, buyer_id, seller_id, title_snapshot, price_snapshot, status) "
                + "VALUES (?, 601, 3, 4, '被下架商品', 12.00, 'PENDING_CONFIRMATION')", orderId);
        jdbc.update("UPDATE products SET current_order_id = ?, trade_status = 'ORDERED' WHERE id = 601", orderId);
    }

    @Test
    void auditDetailShowsProminentRedButton() throws Exception {
        mvc.perform(get("/audit/601").session(session(2, Role.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("强制下架")))
                .andExpect(content().string(containsString("button-danger")));
    }

    @Test
    void denialImageIsServedFromStaticResources() throws Exception {
        mvc.perform(get("/images/no-permission.jpg"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", containsString("image/jpeg")));
    }

    @Test
    void publicDetailCarriesTheEntry() throws Exception {
        mvc.perform(get("/product/detail/601")).andExpect(status().isOk())
                .andExpect(content().string(containsString("强制下架")))
                .andExpect(content().string(containsString("仅管理员可用")));
    }

    @Test
    void ordinaryUserClickingTheEntrySeesRedBoldDenied() throws Exception {
        mvc.perform(get("/audit/601").session(session(3, Role.USER)))
                .andExpect(status().isForbidden())
                .andExpect(content().string(containsString("你的权限不够")))
                .andExpect(content().string(containsString("#c62828")))
                .andExpect(content().string(containsString("/images/no-permission.jpg")));
    }

    @Test
    void closingActiveOrderClearsLockAndWritesLog() throws Exception {
        activeOrder(701);
        audits.forceOff(601, 2L, "卖家涉嫌虚假描述");

        assertThat(jdbc.queryForObject("SELECT status FROM orders WHERE id = 701", String.class)).isEqualTo("ADMIN_CLOSED");
        assertThat(jdbc.queryForObject("SELECT ended_at FROM orders WHERE id = 701", java.sql.Timestamp.class)).isNotNull();
        assertThat(jdbc.queryForObject("SELECT action FROM order_action_logs WHERE order_id = 701", String.class)).isEqualTo("ADMIN_CLOSE_ORDER");
        assertThat(jdbc.queryForObject("SELECT reason FROM order_action_logs WHERE order_id = 701", String.class))
                .isEqualTo("卖家涉嫌虚假描述");
        assertThat(jdbc.queryForObject("SELECT audit_status FROM products WHERE id = 601", String.class)).isEqualTo("BLOCKED");
        assertThat(jdbc.queryForObject("SELECT trade_status FROM products WHERE id = 601", String.class)).isEqualTo("OFF_SHELF");
        assertThat(jdbc.queryForObject("SELECT current_order_id FROM products WHERE id = 601", Long.class)).isNull();
        assertThat(jdbc.queryForObject("SELECT audit_note FROM products WHERE id = 601", String.class))
                .isEqualTo("卖家涉嫌虚假描述");
    }

    @Test
    void completedOrderIsNotUndone() throws Exception {
        jdbc.update("INSERT INTO orders (id, product_id, buyer_id, seller_id, title_snapshot, price_snapshot, status, completed_at) "
                + "VALUES (702, 601, 3, 4, '被下架商品', 12.00, 'COMPLETED', CURRENT_TIMESTAMP)");
        jdbc.update("UPDATE products SET trade_status = 'SOLD' WHERE id = 601");

        audits.forceOff(601, 2L, "成交后发现违规");

        assertThat(jdbc.queryForObject("SELECT status FROM orders WHERE id = 702", String.class)).isEqualTo("COMPLETED");
        assertThat(jdbc.queryForObject("SELECT ended_at FROM orders WHERE id = 702", java.sql.Timestamp.class)).isNull();
        assertThat(jdbc.queryForObject("SELECT trade_status FROM products WHERE id = 601", String.class)).isEqualTo("SOLD");
        assertThat(jdbc.queryForObject("SELECT audit_status FROM products WHERE id = 601", String.class)).isEqualTo("BLOCKED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM order_action_logs WHERE order_id = 702", Integer.class)).isZero();
    }

    @Test
    void productWithoutOrderIsBlockedDirectly() throws Exception {
        audits.forceOff(601, 2L, "违规内容");
        assertThat(jdbc.queryForObject("SELECT audit_status FROM products WHERE id = 601", String.class)).isEqualTo("BLOCKED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM order_action_logs", Integer.class)).isZero();
    }

    static String outcome(Runnable action) {
        try { action.run(); return "OK"; } catch (BusinessException exception) { return exception.error().name(); }
    }

    /** T4 验收：下单与强制下架竞争时，最终状态必须一致——商品必被屏蔽，且不残留占用中的订单。 */
    @Test
    void concurrentOrderAndForceOffKeepOneConsistentOutcome() throws Exception {
        var start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var ordering = pool.submit(() -> {
                start.await();
                return outcome(() -> states.createOrder(new SessionUser(3L, "买家", Role.USER), 601));
            });
            var blocking = pool.submit(() -> {
                start.await();
                return outcome(() -> audits.forceOff(601, 2L, "并发下架"));
            });
            start.countDown();
            String orderOutcome = ordering.get(10, TimeUnit.SECONDS);
            String blockOutcome = blocking.get(10, TimeUnit.SECONDS);

            assertThat(blockOutcome).isEqualTo("OK");
            assertThat(jdbc.queryForObject("SELECT audit_status FROM products WHERE id = 601", String.class))
                    .isEqualTo("BLOCKED");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM orders WHERE product_id = 601"
                    + " AND status IN ('PENDING_CONFIRMATION','WAITING_HANDOVER')", Integer.class)).isZero();

            var statuses = jdbc.query("SELECT status FROM orders WHERE product_id = 601",
                    (rs, n) -> rs.getString(1));
            if (statuses.isEmpty()) {
                assertThat(orderOutcome).isNotEqualTo("OK");
            } else {
                assertThat(orderOutcome).isEqualTo("OK");
                assertThat(statuses).containsOnly("ADMIN_CLOSED");
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM order_action_logs WHERE action = 'ADMIN_CLOSE_ORDER'", Integer.class))
                        .isEqualTo(1);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void blankReasonIsRejected() throws Exception {
        assertThatThrownBy(() -> audits.forceOff(601, 2L, "   "))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).error())
                .isEqualTo(ErrorCode.INVALID_ARGUMENT);
        assertThat(jdbc.queryForObject("SELECT audit_status FROM products WHERE id = 601", String.class)).isEqualTo("APPROVED");
    }

    @Test
    void repeatedForceOffDoesNotAddAnotherAuditEntry() throws Exception {
        audits.forceOff(601, 2L, "第一次");
        audits.forceOff(601, 2L, "第二次");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM trade_moderation_logs WHERE product_id = 601", Integer.class))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT audit_note FROM products WHERE id = 601", String.class))
                .isEqualTo("第一次");
    }

    @Test
    void ordinaryUserCannotForceOffThroughService() throws Exception {
        var user = new SessionUser(3L, "买家", Role.USER);
        assertThatThrownBy(() -> audits.forceOff(601, 3L, "越权下架"))
                .isInstanceOf(BusinessException.class);
        assertThat(jdbc.queryForObject("SELECT audit_status FROM products WHERE id = 601", String.class)).isEqualTo("APPROVED");
    }

    @Test
    void reportDispositionClosesOrderAndVoidsPendingAppointment() throws Exception {
        long orderId = 704;
        activeOrder(orderId);
        states.acceptOrder(new SessionUser(4L, "卖家", Role.USER), orderId);
        var change = states.requestAppointment(new SessionUser(3L, "买家", Role.USER),
                orderId, 911L, 15, OffsetDateTime.now().plusDays(1).withNano(0), "待确认的预约");
        jdbc.update("""
                INSERT INTO product_reports (id, reporter_id, product_id, reason, category)
                VALUES (705, 3, 601, '合成测试举报', 'QUALITY')
                """);

        mvc.perform(post("/admin/report/705/handle-and-block").session(session(2, Role.ADMIN))
                        .with(csrf()).param("note", "核实并关单"))
                .andExpect(redirectedUrl("/admin/report/list"));

        assertThat(jdbc.queryForObject("SELECT status FROM orders WHERE id = ?", String.class, orderId))
                .isEqualTo("ADMIN_CLOSED");
        assertThat(jdbc.queryForObject("SELECT status FROM order_change_requests WHERE id = ?",
                String.class, change.requestId())).isEqualTo("VOIDED");
        assertThat(jdbc.queryForObject("SELECT status FROM product_reports WHERE id = 705", String.class))
                .isEqualTo("PROCESSED");
        assertThat(jdbc.queryForObject("SELECT action FROM trade_moderation_logs WHERE order_id = ?",
                String.class, orderId)).isEqualTo("FORCE_OFF_SHELF");
    }

    @Test
    void adminPostFromUiBlocksAndRedirects() throws Exception {
        activeOrder(703);
        mvc.perform(post("/audit/601/block").session(session(2, Role.ADMIN)).with(csrf())
                        .param("reason", "页面提交的下架原因"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/audit/list"));
        assertThat(jdbc.queryForObject("SELECT status FROM orders WHERE id = 703", String.class)).isEqualTo("ADMIN_CLOSED");
        assertThat(jdbc.queryForObject("SELECT audit_status FROM products WHERE id = 601", String.class)).isEqualTo("BLOCKED");
    }
}
