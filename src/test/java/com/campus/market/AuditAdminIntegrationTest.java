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

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 成员C：商品审核与后台用户管理。 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:audit_admin_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("preview")
class AuditAdminIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void seed() {
        jdbc.update("DELETE FROM product_messages");
        jdbc.update("DELETE FROM favorites");
        jdbc.update("DELETE FROM products");
        jdbc.update("DELETE FROM users");
        jdbc.update("INSERT INTO users (id, account, password_hash, nickname, role, enabled) VALUES "
                + "(1, 'seller', 'x', '卖家同学', 'USER', TRUE), "
                + "(2, 'admin', 'x', '管理员', 'ADMIN', TRUE), "
                + "(3, 'buyer', 'x', '买家同学', 'USER', TRUE)");
        jdbc.update("INSERT INTO products (id, seller_id, title, category_id, area_id, price, description, audit_status, trade_status) "
                + "VALUES (101, 1, '高数教材', 1, 1, 25.00, '九成新', 'PENDING', 'ON_SALE'), "
                + "(102, 1, '旧台灯', 1, 1, 15.00, '功能正常', 'APPROVED', 'ON_SALE')");
    }

    MockHttpSession session(long id, Role role) {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(SessionKeys.CURRENT_USER, new SessionUser(id, "nick", role));
        return session;
    }

    @Test
    void adminSeesPendingProductsOnly() throws Exception {
        mvc.perform(get("/audit/list").session(session(2, Role.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(view().name("audit/product-list"))
                .andExpect(content().string(containsString("高数教材")));
    }

    @Test
    void ordinaryUserCannotReachAuditPage() throws Exception {
        mvc.perform(get("/audit/list").session(session(3, Role.USER)))
                .andExpect(status().isForbidden());
    }

    @Test
    void anonymousIsRedirectedToLogin() throws Exception {
        mvc.perform(get("/audit/list")).andExpect(status().isFound())
                .andExpect(redirectedUrl("/login?required=true"));
    }

    @Test
    void approveWritesStickerAndLeavesTradeStatus() throws Exception {
        mvc.perform(post("/audit/101/approve").session(session(2, Role.ADMIN)).with(csrf()))
                .andExpect(status().is3xxRedirection());
        var row = jdbc.queryForMap("SELECT audit_status, trade_status, audited_by FROM products WHERE id = 101");
        assertThat(row.get("audit_status")).isEqualTo("APPROVED");
        assertThat(row.get("trade_status")).isEqualTo("ON_SALE");
        assertThat(((Number) row.get("audited_by")).longValue()).isEqualTo(2L);
    }

    @Test
    void rejectKeepsProductOffPublicListWithoutTouchingTradeStatus() throws Exception {
        mvc.perform(post("/audit/101/reject").session(session(2, Role.ADMIN)).with(csrf())
                        .param("note", "图片与描述不符"))
                .andExpect(status().is3xxRedirection());
        var row = jdbc.queryForMap("SELECT audit_status, trade_status, audit_note FROM products WHERE id = 101");
        assertThat(row.get("audit_status")).isEqualTo("REJECTED");
        assertThat(row.get("trade_status")).isEqualTo("ON_SALE");
        assertThat(row.get("audit_note")).isEqualTo("图片与描述不符");
    }

    @Test
    void alreadyAuditedProductCannotBeAuditedAgain() throws Exception {
        mvc.perform(post("/audit/102/approve").session(session(2, Role.ADMIN)).with(csrf()))
                .andExpect(status().isConflict());
    }

    @Test
    void adminSeesUserList() throws Exception {
        mvc.perform(get("/admin/user/list").session(session(2, Role.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/user-list"))
                .andExpect(content().string(containsString("卖家同学")));
    }

    @Test
    void userManagementRequiresAdmin() throws Exception {
        mvc.perform(get("/admin/user/list").session(session(3, Role.USER)))
                .andExpect(status().isForbidden());
    }

    @Test
    void disablingUserRevokesSession() throws Exception {
        mvc.perform(post("/admin/user/3/disable").session(session(2, Role.ADMIN)).with(csrf()))
                .andExpect(status().is3xxRedirection());
        assertThat(jdbc.queryForObject("SELECT enabled FROM users WHERE id = 3", Boolean.class)).isFalse();
        assertThat(jdbc.queryForObject("SELECT credential_version FROM users WHERE id = 3", Long.class)).isGreaterThan(0L);
        mvc.perform(get("/user/center").session(session(3, Role.USER)))
                .andExpect(status().isFound());
    }

    @Test
    void adminCannotDisableSelf() throws Exception {
        mvc.perform(post("/admin/user/2/disable").session(session(2, Role.ADMIN)).with(csrf()))
                .andExpect(status().is3xxRedirection());
        assertThat(jdbc.queryForObject("SELECT enabled FROM users WHERE id = 2", Boolean.class)).isTrue();
    }

    @Test
    void homePageRendersAnnouncementPopup() throws Exception {
        jdbc.update("DELETE FROM announcements");
        jdbc.update("INSERT INTO announcements (id, title, content, status, published_at) VALUES "
                + "(301, '进站公告', '欢迎来到校园集市', 'PUBLISHED', CURRENT_TIMESTAMP)");
        mvc.perform(get("/")).andExpect(status().isOk())
                .andExpect(content().string(containsString("announcementModal")))
                .andExpect(content().string(containsString("欢迎来到校园集市")));
    }

    @Test
    void homePageHasNoPopupWhenNoAnnouncement() throws Exception {
        jdbc.update("DELETE FROM announcements");
        mvc.perform(get("/")).andExpect(status().isOk())
                .andExpect(content().string(not(containsString("announcementModal"))));
    }
}