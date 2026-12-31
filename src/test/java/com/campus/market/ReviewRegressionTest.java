package com.campus.market;

import java.sql.Timestamp;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import com.campus.market.common.auth.SessionKeys;
import com.campus.market.common.auth.SessionUser;
import com.campus.market.common.status.Role;
import com.campus.market.module.audit.service.ProductAuditService;
import com.campus.market.module.user.service.AdminUserService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 组长 2026-10-19 验收反馈的 6 个缺陷的回归用例（原 ReviewRegressionTest 只在组长机器上，
 * 本机按反馈描述重建）。修复前 6 个用例全部复现缺陷，修复后应全部通过。
 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:review_regression_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("preview")
class ReviewRegressionTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired AdminUserService adminUsers;
    @Autowired ProductAuditService audits;

    @BeforeEach
    void seed() {
        jdbc.update("DELETE FROM product_messages");
        jdbc.update("DELETE FROM favorites");
        jdbc.update("DELETE FROM statistics_reset");
        jdbc.update("DELETE FROM announcements");
        jdbc.update("DELETE FROM products");
        jdbc.update("DELETE FROM users");
        jdbc.update("INSERT INTO users (id, account, password_hash, nickname, role, enabled) VALUES "
                + "(1, 'seller', 'x', '卖家同学', 'USER', TRUE), "
                + "(2, 'admin', 'x', '管理员甲', 'ADMIN', TRUE), "
                + "(3, 'buyer', 'x', '买家同学', 'USER', TRUE), "
                + "(4, 'admin2', 'x', '管理员乙', 'ADMIN', TRUE)");
        jdbc.update("INSERT INTO products (id, seller_id, title, category_id, area_id, price, description, audit_status, trade_status) "
                + "VALUES (501, 1, '待审教材', 1, 1, 25.00, '审核详情专用描述', 'PENDING', 'ON_SALE'), "
                + "(502, 1, '并发审核商品', 1, 1, 15.00, '并发测试', 'PENDING', 'ON_SALE')");
    }

    MockHttpSession session(long id, Role role) {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(SessionKeys.CURRENT_USER, new SessionUser(id, "nick", role));
        return session;
    }

    /** #1 [P1] 两个管理员同时互停，启用管理员数不能归零。 */
    @Test
    void concurrentMutualDisableKeepsAtLeastOneAdminEnabled() throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        AtomicReference<String> a = new AtomicReference<>("pending");
        AtomicReference<String> b = new AtomicReference<>("pending");
        Thread t1 = new Thread(() -> {
            try { start.await(); adminUsers.disable(4, 2); a.set("ok"); }
            catch (Exception e) { a.set(e.getMessage()); }
        });
        Thread t2 = new Thread(() -> {
            try { start.await(); adminUsers.disable(2, 4); b.set("ok"); }
            catch (Exception e) { b.set(e.getMessage()); }
        });
        t1.start(); t2.start(); start.countDown();
        t1.join(30000); t2.join(30000);

        long enabledAdmins = jdbc.queryForObject(
                "SELECT COUNT(*) FROM users WHERE role = 'ADMIN' AND enabled = TRUE", Long.class);
        assertThat(enabledAdmins).isEqualTo(1);
        // 恰好一方成功、一方被 STATE_CONFLICT 拒绝
        long okCount = (a.get().equals("ok") ? 1 : 0) + (b.get().equals("ok") ? 1 : 0);
        assertThat(okCount).isEqualTo(1);
    }

    /** #2 [P1] 管理员能打开待审商品详情；公开详情页对 PENDING 仍是 404。 */
    @Test
    void adminCanOpenPendingProductDetail() throws Exception {
        mvc.perform(get("/audit/501").session(session(2, Role.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(view().name("audit/product-detail"))
                .andExpect(content().string(containsString("待审教材")))
                .andExpect(content().string(containsString("审核详情专用描述")));
        // 公开详情页不向任何人展示待审商品
        mvc.perform(get("/product/detail/501")).andExpect(status().isNotFound());
        // 审核详情仍需管理员
        mvc.perform(get("/audit/501").session(session(3, Role.USER))).andExpect(status().isForbidden());
        mvc.perform(get("/audit/501")).andExpect(status().isFound())
                .andExpect(redirectedUrl("/login?required=true"));
    }

    /** #3 [P2] 同一商品并发「通过 + 驳回」只能成功一次。 */
    @Test
    void concurrentApproveAndRejectOnlyOneWins() throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        AtomicReference<String> approve = new AtomicReference<>("pending");
        AtomicReference<String> reject = new AtomicReference<>("pending");
        Thread t1 = new Thread(() -> {
            try { start.await(); audits.decide(502, true, 2, null); approve.set("ok"); }
            catch (Exception e) { approve.set(e.getMessage()); }
        });
        Thread t2 = new Thread(() -> {
            try { start.await(); audits.decide(502, false, 2, "描述不清"); reject.set("ok"); }
            catch (Exception e) { reject.set(e.getMessage()); }
        });
        t1.start(); t2.start(); start.countDown();
        t1.join(30000); t2.join(30000);

        long okCount = (approve.get().equals("ok") ? 1 : 0) + (reject.get().equals("ok") ? 1 : 0);
        assertThat(okCount).isEqualTo(1);
        String status = jdbc.queryForObject("SELECT audit_status FROM products WHERE id = 502", String.class);
        assertThat(status).isIn("APPROVED", "REJECTED");
        assertThat(status).isNotEqualTo("PENDING");
    }

    /** #4 [P2] 首页公告弹窗：渲染输出必须带脚本（修复前脚本在 fragment 外被丢弃）。 */
    @Test
    void homePageRendersPopupScriptNotJustDiv() throws Exception {
        jdbc.update("INSERT INTO announcements (id, title, content, status, published_at) VALUES "
                + "(301, '进站公告', '欢迎来到校园集市', 'PUBLISHED', CURRENT_TIMESTAMP)");
        mvc.perform(get("/")).andExpect(status().isOk())
                .andExpect(content().string(containsString("announcementModal")))
                .andExpect(content().string(containsString("cm-popup-announcement-id")))
                .andExpect(content().string(containsString("is-open")));
    }

    /** #5 [P2] 驳回表单必须有原因输入框。 */
    @Test
    void rejectFormHasReasonInput() throws Exception {
        mvc.perform(get("/audit/list").session(session(2, Role.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("name=\"note\"")))
                .andExpect(content().string(containsString("驳回原因")));
    }

    /** #6 [P2] 清空统计后，旧商品的新成交按售出时间计入当天与总量。 */
    @Test
    void resetStillCountsNewSaleOfOldProduct() throws Exception {
        // 两件都是昨天发布、已售出；601 稍后在清零之后产生售出时间，602 保持无售出时间
        jdbc.update("INSERT INTO products (id, seller_id, title, category_id, area_id, price, description, audit_status, trade_status, created_at) "
                + "VALUES (601, 1, '旧教材A', 1, 1, 10.00, '旧商品', 'APPROVED', 'SOLD', DATEADD('DAY', -1, CURRENT_TIMESTAMP)), "
                + "(602, 1, '旧教材B', 1, 1, 10.00, '旧商品', 'APPROVED', 'SOLD', DATEADD('DAY', -1, CURRENT_TIMESTAMP))");
        mvc.perform(post("/admin/statistics/reset").session(session(2, Role.ADMIN)).with(csrf()))
                .andExpect(status().is3xxRedirection());
        // 601 在清零后售出：sold_at 取清零时间 + 1 秒，确保严格晚于 reset_at
        jdbc.update("UPDATE products SET sold_at = DATEADD('SECOND', 1, (SELECT MAX(reset_at) FROM statistics_reset)) WHERE id = 601");

        mvc.perform(get("/admin/statistics/chart-data").param("days", "7"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.dailyShopAndSold[6].sold").value(1))
                .andExpect(jsonPath("$.data.totals.productTotal").value(0))
                .andExpect(jsonPath("$.data.totals.soldProducts").value(1));
        // 602 无售出时间 → 回退创建时间 → 早于清零 → 不计入
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM products WHERE id = 602 AND sold_at IS NULL", Long.class))
                .isEqualTo(1);
    }

    /** #6b [P2] 清零后成交率不能超过 100%：分母覆盖「清零后成交、但创建于清零前」的旧商品。 */
    @Test
    void soldRateNeverExceedsHundredAfterReset() throws Exception {
        // 旧商品 701：昨天创建（早于清零），清零之后成交
        jdbc.update("INSERT INTO products (id, seller_id, title, category_id, area_id, price, description, audit_status, trade_status, created_at) "
                + "VALUES (701, 1, '旧教材C', 1, 1, 10.00, '旧商品', 'APPROVED', 'SOLD', DATEADD('DAY', -1, CURRENT_TIMESTAMP))");
        mvc.perform(post("/admin/statistics/reset").session(session(2, Role.ADMIN)).with(csrf()))
                .andExpect(status().is3xxRedirection());
        // 清零后：旧商品 701 成交，新商品 702 上架并成交 → 商品总数 1、成交数 2
        jdbc.update("UPDATE products SET sold_at = DATEADD('SECOND', 1, (SELECT MAX(reset_at) FROM statistics_reset)) WHERE id = 701");
        jdbc.update("INSERT INTO products (id, seller_id, title, category_id, area_id, price, description, audit_status, trade_status, created_at, sold_at) "
                + "VALUES (702, 2, '新教材', 1, 1, 10.00, '新商品', 'APPROVED', 'SOLD', "
                + "DATEADD('SECOND', 1, (SELECT MAX(reset_at) FROM statistics_reset)), "
                + "DATEADD('SECOND', 1, (SELECT MAX(reset_at) FROM statistics_reset)))");

        mvc.perform(get("/admin/statistics/chart-data").param("days", "7"))
                .andExpect(jsonPath("$.data.totals.productTotal").value(1))
                .andExpect(jsonPath("$.data.totals.soldProducts").value(2))
                .andExpect(jsonPath("$.data.totals.soldRate").value(100.0));
    }
}