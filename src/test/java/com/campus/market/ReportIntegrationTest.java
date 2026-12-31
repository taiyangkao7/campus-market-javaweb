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
import org.springframework.test.web.servlet.MvcResult;
import com.campus.market.common.auth.SessionKeys;
import com.campus.market.common.auth.SessionUser;
import com.campus.market.common.status.Role;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 成员C T5：举报落库（ProductReportSubmission 实现）与后台受理留痕。 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:product_report_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("preview")
class ReportIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void seed() {
        jdbc.update("DELETE FROM trade_moderation_logs");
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
        jdbc.update("INSERT INTO categories (id, name, enabled) VALUES (901, '举报测试分类', TRUE)");
        jdbc.update("INSERT INTO meeting_areas (id, name, enabled) VALUES (911, '举报测试区域', TRUE)");
        jdbc.update("INSERT INTO users (id, account, password_hash, nickname, role, enabled) VALUES "
                + "(2, 'reportadmin', 'x', '管理员', 'ADMIN', TRUE), "
                + "(3, 'reporter', 'x', '举报同学', 'USER', TRUE)");
        jdbc.update("INSERT INTO products (id, seller_id, title, category_id, area_id, price, description, audit_status, trade_status) "
                + "VALUES (601, 3, '公开商品', 901, 911, 9.00, '描述', 'APPROVED', 'ON_SALE')");
        jdbc.update("INSERT INTO products (id, seller_id, title, category_id, area_id, price, description, audit_status, trade_status) "
                + "VALUES (602, 3, '待审商品', 901, 911, 9.00, '描述', 'PENDING', 'ON_SALE')");
    }

    MockHttpSession session(long id, Role role) {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(SessionKeys.CURRENT_USER, new SessionUser(id, "nick", role));
        return session;
    }

    long pendingReportId() {
        return jdbc.queryForObject("SELECT id FROM product_reports WHERE status = 'PENDING'", Long.class);
    }

    @Test
    void reportFormIsOpenNowThatSubmissionExists() throws Exception {
        mvc.perform(get("/product/601/report").session(session(3, Role.USER)))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("举报功能暂未开放"))))
                .andExpect(content().string(containsString("提交举报")));
    }

    @Test
    void submitPersistsPendingReport() throws Exception {
        mvc.perform(post("/product/601/report").contentType("application/x-www-form-urlencoded").session(session(3, Role.USER)).with(csrf())
                        .param("reason", "  描述与实际不符  ").param("category", "OBSCENE"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/product/list"));
        assertThat(jdbc.queryForObject("SELECT status FROM product_reports WHERE product_id = 601", String.class))
                .isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("SELECT reason FROM product_reports WHERE product_id = 601", String.class))
                .isEqualTo("描述与实际不符");
        assertThat(jdbc.queryForObject("SELECT category FROM product_reports WHERE product_id = 601", String.class))
                .isEqualTo("OBSCENE");
    }

    @Test
    void duplicatePendingReportDoesNotCreateAnotherRecord() throws Exception {
        mvc.perform(post("/product/601/report").contentType("application/x-www-form-urlencoded").session(session(3, Role.USER)).with(csrf()).param("reason", "第一次"))
                .andExpect(status().is3xxRedirection());
        mvc.perform(post("/product/601/report").contentType("application/x-www-form-urlencoded").session(session(3, Role.USER)).with(csrf()).param("reason", "第二次"))
                .andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM product_reports WHERE product_id = 601", Integer.class))
                .isEqualTo(1);
    }

    @Test
    void notYetApprovedProductCannotBeReported() throws Exception {
        mvc.perform(post("/product/602/report").contentType("application/x-www-form-urlencoded").session(session(3, Role.USER)).with(csrf()).param("reason", "待审商品"))
                .andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM product_reports", Integer.class)).isZero();
    }

    @Test
    void blankReasonIsRejected() throws Exception {
        mvc.perform(post("/product/601/report").contentType("application/x-www-form-urlencoded").session(session(3, Role.USER)).with(csrf()).param("reason", "   "))
                .andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM product_reports", Integer.class)).isZero();
    }

    @Test
    void anonymousCannotOpenReportForm() throws Exception {
        mvc.perform(get("/product/601/report")).andExpect(status().isFound())
                .andExpect(redirectedUrl("/login?required=true"));
    }

    @Test
    void adminListShowsPendingReportAndHandleLeavesTrace() throws Exception {
        mvc.perform(post("/product/601/report").contentType("application/x-www-form-urlencoded").session(session(3, Role.USER)).with(csrf()).param("reason", "假货"))
                .andExpect(status().is3xxRedirection());
        long id = pendingReportId();
        mvc.perform(get("/admin/report/list").session(session(2, Role.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/report-list"))
                .andExpect(content().string(containsString("公开商品")))
                .andExpect(content().string(containsString("假货")));

        mvc.perform(post("/admin/report/" + id + "/handle").session(session(2, Role.ADMIN)).with(csrf())
                        .param("decision", "PROCESSED").param("note", "已核实并要求卖家下架"))
                .andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/admin/report/list"));

        assertThat(jdbc.queryForObject("SELECT status FROM product_reports WHERE id = ?", String.class, id))
                .isEqualTo("PROCESSED");
        assertThat(jdbc.queryForObject("SELECT handler_id FROM product_reports WHERE id = ?", Long.class, id))
                .isEqualTo(2L);
        assertThat(jdbc.queryForObject("SELECT handled_at FROM product_reports WHERE id = ?", java.sql.Timestamp.class, id))
                .isNotNull();
        assertThat(jdbc.queryForObject("SELECT handle_note FROM product_reports WHERE id = ?", String.class, id))
                .isEqualTo("已核实并要求卖家下架");
    }

    @Test
    void handlingTwiceReportsStateConflict() throws Exception {
        mvc.perform(post("/product/601/report").contentType("application/x-www-form-urlencoded").session(session(3, Role.USER)).with(csrf()).param("reason", "重复处理测试"))
                .andExpect(status().is3xxRedirection());
        long id = pendingReportId();
        mvc.perform(post("/admin/report/" + id + "/handle").session(session(2, Role.ADMIN)).with(csrf())
                .param("decision", "DISMISSED").param("note", "证据不足")).andExpect(status().is3xxRedirection());
        MvcResult second = mvc.perform(post("/admin/report/" + id + "/handle").session(session(2, Role.ADMIN)).with(csrf())
                        .param("decision", "PROCESSED").param("note", "再处理一次"))
                .andExpect(status().is3xxRedirection()).andReturn();
        assertThat((String) second.getFlashMap().get("errorMessage")).contains("已被处理");
        assertThat(jdbc.queryForObject("SELECT status FROM product_reports WHERE id = ?", String.class, id))
                .isEqualTo("DISMISSED");
    }

    @Test
    void blankHandleNoteIsRejected() throws Exception {
        mvc.perform(post("/product/601/report").contentType("application/x-www-form-urlencoded").session(session(3, Role.USER)).with(csrf()).param("reason", "空说明测试"))
                .andExpect(status().is3xxRedirection());
        long id = pendingReportId();
        MvcResult result = mvc.perform(post("/admin/report/" + id + "/handle").session(session(2, Role.ADMIN)).with(csrf())
                        .param("decision", "PROCESSED").param("note", "  "))
                .andExpect(status().is3xxRedirection()).andReturn();
        assertThat(result.getFlashMap().get("errorMessage")).isNotNull();
        assertThat(jdbc.queryForObject("SELECT status FROM product_reports WHERE id = ?", String.class, id))
                .isEqualTo("PENDING");
    }

    @Test
    void afterDismissalTheSamePersonCanReportAgain() throws Exception {
        mvc.perform(post("/product/601/report").contentType("application/x-www-form-urlencoded").session(session(3, Role.USER)).with(csrf()).param("reason", "第一次"))
                .andExpect(status().is3xxRedirection());
        long first = pendingReportId();
        mvc.perform(post("/admin/report/" + first + "/handle").session(session(2, Role.ADMIN)).with(csrf())
                .param("decision", "DISMISSED").param("note", "不成立")).andExpect(status().is3xxRedirection());
        mvc.perform(post("/product/601/report").contentType("application/x-www-form-urlencoded").session(session(3, Role.USER)).with(csrf()).param("reason", "处理后又发现"))
                .andExpect(status().is3xxRedirection());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM product_reports WHERE product_id = 601", Integer.class))
                .isEqualTo(2);
    }

    @Test
    void productReportHidesPublicPagesAndKeepsAdminEvidenceAvailable() throws Exception {
        mvc.perform(get("/")).andExpect(content().string(containsString("公开商品")));
        mvc.perform(get("/product/list").param("keyword", "公开商品"))
                .andExpect(content().string(containsString("公开商品")));
        mvc.perform(post("/product/601/report").contentType("application/x-www-form-urlencoded")
                        .session(session(3, Role.USER)).with(csrf())
                        .param("reason", "疑似管制刀具").param("category", "DANGEROUS"))
                .andExpect(status().is3xxRedirection());

        mvc.perform(get("/")).andExpect(content().string(not(containsString("公开商品"))));
        mvc.perform(get("/product/list").param("keyword", "公开商品"))
                .andExpect(status().isOk()).andExpect(content().string(not(containsString("/product/detail/601"))));
        mvc.perform(get("/api/public/products").param("keyword", "公开商品"))
                .andExpect(jsonPath("$.data.total").value(0));
        mvc.perform(get("/product/detail/601")).andExpect(status().isNotFound());
        mvc.perform(get("/api/public/products/601/images")).andExpect(status().isNotFound());
        mvc.perform(post("/api/orders/create").session(session(2, Role.ADMIN)).with(csrf())
                        .contentType("application/json").content("{\"productId\":601}"))
                .andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("SELECT trade_status FROM products WHERE id = 601", String.class))
                .isEqualTo("ON_SALE");

        mvc.perform(get("/admin/report/list").session(session(2, Role.ADMIN)))
                .andExpect(content().string(containsString("/audit/601?fromReport=true")))
                .andExpect(content().string(containsString("疑似管制刀具")));
        mvc.perform(get("/audit/601").param("fromReport", "true").session(session(3, Role.USER)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/audit/601").param("fromReport", "true").session(session(2, Role.ADMIN)))
                .andExpect(status().isOk()).andExpect(content().string(containsString("公开商品")))
                .andExpect(content().string(containsString("返回举报受理")));
    }

    @Test
    void processedProductReportRemainsHiddenAfterAnotherReportIsDismissed() throws Exception {
        jdbc.update("""
                INSERT INTO product_reports(reporter_id, product_id, reason, status)
                VALUES (2, 601, '已核实的举报', 'PROCESSED'), (3, 601, '待核实的举报', 'PENDING')
                """);
        long pending = pendingReportId();
        mvc.perform(post("/admin/report/" + pending + "/handle").session(session(2, Role.ADMIN)).with(csrf())
                        .param("decision", "DISMISSED").param("note", "此条不成立"))
                .andExpect(status().is3xxRedirection());
        mvc.perform(get("/product/detail/601")).andExpect(status().isNotFound());
    }

    @Test
    void messageCanBePostedAndReported() throws Exception {
        mvc.perform(post("/product/601/message").contentType("application/x-www-form-urlencoded")
                        .session(session(3, Role.USER)).with(csrf()).param("content", "这个还在吗？"))
                .andExpect(status().is3xxRedirection());
        long messageId = jdbc.queryForObject("SELECT id FROM product_messages WHERE product_id = 601", Long.class);

        mvc.perform(get("/product/detail/601"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("这个还在吗？")))
                .andExpect(content().string(containsString("/message/" + messageId + "/report")));

        mvc.perform(get("/message/" + messageId + "/report").session(session(3, Role.USER)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("被举报的留言")))
                .andExpect(content().string(containsString("这个还在吗？")))
                .andExpect(content().string(containsString("虚假或误导信息")))
                .andExpect(content().string(not(containsString("伪劣物品"))));

        mvc.perform(post("/message/" + messageId + "/report").contentType("application/x-www-form-urlencoded")
                        .session(session(3, Role.USER)).with(csrf())
                        .param("reason", "这条留言在辱骂").param("category", "OBSCENE"))
                .andExpect(status().is3xxRedirection());

        assertThat(jdbc.queryForObject("SELECT target_type FROM product_reports WHERE message_id = ?", String.class, messageId))
                .isEqualTo("MESSAGE");
        mvc.perform(get("/product/detail/601")).andExpect(status().isOk());
        mvc.perform(get("/admin/report/list").session(session(2, Role.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("留言：")))
                .andExpect(content().string(containsString("色情低俗或辱骂")));
    }

    @Test
    void duplicateMessageReportIsRejected() throws Exception {
        mvc.perform(post("/product/601/message").contentType("application/x-www-form-urlencoded")
                        .session(session(3, Role.USER)).with(csrf()).param("content", "垃圾留言"))
                .andExpect(status().is3xxRedirection());
        long messageId = jdbc.queryForObject("SELECT id FROM product_messages WHERE product_id = 601", Long.class);
        mvc.perform(post("/message/" + messageId + "/report").contentType("application/x-www-form-urlencoded")
                        .session(session(3, Role.USER)).with(csrf())
                        .param("reason", "第一次").param("category", "DANGEROUS"))
                .andExpect(status().is3xxRedirection());
        mvc.perform(post("/message/" + messageId + "/report").contentType("application/x-www-form-urlencoded")
                        .session(session(3, Role.USER)).with(csrf())
                        .param("reason", "第二次").param("category", "DANGEROUS"))
                .andExpect(status().is3xxRedirection());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM product_reports WHERE message_id = ?", Integer.class, messageId))
                .isEqualTo(1);
    }

    @Test
    void dismissingTheOnlyReportRestoresPublicVisibility() throws Exception {
        mvc.perform(post("/product/601/report").contentType("application/x-www-form-urlencoded")
                        .session(session(3, Role.USER)).with(csrf())
                        .param("reason", "举报不实").param("category", "DANGEROUS"))
                .andExpect(status().is3xxRedirection());
        long id = pendingReportId();
        mvc.perform(post("/admin/report/" + id + "/handle").session(session(2, Role.ADMIN)).with(csrf())
                .param("decision", "DISMISSED").param("note", "核实后不成立")).andExpect(status().is3xxRedirection());
        mvc.perform(get("/product/detail/601")).andExpect(status().isOk());
        mvc.perform(get("/")).andExpect(content().string(containsString("公开商品")));
        mvc.perform(get("/product/list")).andExpect(content().string(containsString("公开商品")));
    }

    @Test
    void handleAndBlockTakesDownTheReportedProduct() throws Exception {
        mvc.perform(post("/product/601/report").contentType("application/x-www-form-urlencoded")
                        .session(session(3, Role.USER)).with(csrf())
                        .param("reason", "确认是违禁品").param("category", "DANGEROUS"))
                .andExpect(status().is3xxRedirection());
        long id = pendingReportId();

        mvc.perform(post("/admin/report/" + id + "/handle-and-block").session(session(2, Role.ADMIN))
                        .with(csrf()).param("note", "核实确为管制器具，强制下架"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/report/list"));

        assertThat(jdbc.queryForObject("SELECT status FROM product_reports WHERE id = ?", String.class, id))
                .isEqualTo("PROCESSED");
        assertThat(jdbc.queryForObject("SELECT handler_id FROM product_reports WHERE id = ?", Long.class, id))
                .isEqualTo(2L);
        assertThat(jdbc.queryForObject("SELECT audit_status FROM products WHERE id = 601", String.class))
                .isEqualTo("BLOCKED");
        mvc.perform(get("/product/detail/601")).andExpect(status().isNotFound());
    }

    @Test
    void ordinaryUserCannotOpenAdminReportList() throws Exception {
        mvc.perform(get("/admin/report/list").session(session(3, Role.USER))).andExpect(status().isForbidden());
    }
}
