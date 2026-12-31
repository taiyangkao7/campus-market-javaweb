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
import com.campus.market.common.auth.SessionKeys;
import com.campus.market.common.auth.SessionUser;
import com.campus.market.common.status.Role;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 审核退回问题三：商品已删除/下架后，普通用户不能通过留言举报地址读到留言原文。
 * 管理员另有明确的证据入口 /admin/report/message/{id}，不受商品可见性限制。
 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:message_report_visibility_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("preview")
class MessageReportVisibilityTest {
    private static final long VISIBLE_PRODUCT = 601;
    private static final long MESSAGE = 701;
    private static final String CONTENT = "这条留言被隐藏前的原文";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void seed() {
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
        jdbc.update("INSERT INTO categories (id, name, enabled) VALUES (901, '留言测试分类', TRUE)");
        jdbc.update("INSERT INTO meeting_areas (id, name, enabled) VALUES (911, '留言测试区域', TRUE)");
        jdbc.update("INSERT INTO users (id, account, password_hash, nickname, role, enabled) VALUES "
                + "(2, 'messageadmin', 'x', '管理员', 'ADMIN', TRUE), "
                + "(3, 'messageuser', 'x', '留言同学', 'USER', TRUE)");
        jdbc.update("INSERT INTO products (id, seller_id, title, category_id, area_id, price, description, audit_status, trade_status) "
                + "VALUES (601, 3, '公开商品', 901, 911, 9.00, '描述', 'APPROVED', 'ON_SALE')");
        jdbc.update("INSERT INTO product_messages (id, product_id, author_id, content, hidden) VALUES (?, ?, 3, ?, FALSE)",
                MESSAGE, VISIBLE_PRODUCT, CONTENT);
    }

    MockHttpSession session(long id, Role role) {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(SessionKeys.CURRENT_USER, new SessionUser(id, "nick", role));
        return session;
    }

    private void hideProduct(String column, Object value) {
        jdbc.update("UPDATE products SET " + column + " = ? WHERE id = ?", value, VISIBLE_PRODUCT);
    }

    @Test
    void visibleProductStillOpensTheReportForm() throws Exception {
        mvc.perform(get("/message/" + MESSAGE + "/report").session(session(3, Role.USER)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("举报留言")));
    }

    @Test
    void deletedProductBlocksTheReportForm() throws Exception {
        hideProduct("deleted_at", new java.sql.Timestamp(System.currentTimeMillis()));
        mvc.perform(get("/message/" + MESSAGE + "/report").session(session(3, Role.USER)))
                .andExpect(status().isNotFound());
    }

    @Test
    void blockedProductBlocksTheReportForm() throws Exception {
        hideProduct("audit_status", "BLOCKED");
        mvc.perform(get("/message/" + MESSAGE + "/report").session(session(3, Role.USER)))
                .andExpect(status().isNotFound());
    }

    @Test
    void offShelfProductBlocksTheReportForm() throws Exception {
        hideProduct("trade_status", "OFF_SHELF");
        mvc.perform(get("/message/" + MESSAGE + "/report").session(session(3, Role.USER)))
                .andExpect(status().isNotFound());
    }

    @Test
    void deletedProductBlocksSubmissionToo() throws Exception {
        hideProduct("deleted_at", new java.sql.Timestamp(System.currentTimeMillis()));
        mvc.perform(post("/message/" + MESSAGE + "/report").with(csrf())
                        .session(session(3, Role.USER))
                        .param("reason", "商品已删还想举报")
                        .param("category", "DANGEROUS"))
                .andExpect(status().isNotFound());
    }

    @Test
    void hiddenMessageStaysNotReadable() throws Exception {
        jdbc.update("UPDATE product_messages SET hidden = TRUE WHERE id = ?", MESSAGE);
        mvc.perform(get("/message/" + MESSAGE + "/report").session(session(3, Role.USER)))
                .andExpect(status().isNotFound());
    }

    @Test
    void administratorEvidenceEntryShowsDeletedMessageContent() throws Exception {
        hideProduct("deleted_at", new java.sql.Timestamp(System.currentTimeMillis()));
        mvc.perform(get("/admin/report/message/" + MESSAGE).session(session(2, Role.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(CONTENT)))
                .andExpect(content().string(containsString("已删除")));
    }

    @Test
    void administratorEvidenceEntryRejectsOrdinaryUser() throws Exception {
        mvc.perform(get("/admin/report/message/" + MESSAGE).session(session(3, Role.USER)))
                .andExpect(status().isForbidden());
    }
}
