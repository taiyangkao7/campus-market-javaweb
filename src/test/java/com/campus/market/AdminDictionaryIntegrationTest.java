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
import com.campus.market.module.catalog.repository.DictionaryRepository;
import com.campus.market.module.product.repository.ProductRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 成员C T2：分类与校园区域的后台维护（唯一/停用/删除限制/前台即时生效）。 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:admin_dictionary_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("preview")
class AdminDictionaryIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired DictionaryRepository dictionary;
    @Autowired ProductRepository products;

    @BeforeEach
    void seed() {
        jdbc.update("DELETE FROM product_image_uploads");
        jdbc.update("DELETE FROM product_messages");
        jdbc.update("DELETE FROM favorites");
        jdbc.update("DELETE FROM statistics_reset");
        jdbc.update("DELETE FROM announcements");
        jdbc.update("DELETE FROM products");
        jdbc.update("DELETE FROM users");
        jdbc.update("DELETE FROM categories WHERE id >= 900");
        jdbc.update("DELETE FROM meeting_areas WHERE id >= 900");
        jdbc.update("INSERT INTO categories (id, name, enabled) VALUES (901, '测试分类甲', TRUE)");
        jdbc.update("INSERT INTO meeting_areas (id, name, enabled) VALUES (911, '测试区域甲', TRUE)");
        jdbc.update("INSERT INTO users (id, account, password_hash, nickname, role, enabled) VALUES "
                + "(2, 'dictadmin', 'x', '管理员', 'ADMIN', TRUE), "
                + "(3, 'dictuser', 'x', '普通同学', 'USER', TRUE)");
    }

    MockHttpSession session(long id, Role role) {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(SessionKeys.CURRENT_USER, new SessionUser(id, "nick", role));
        return session;
    }

    void product(long id, long categoryId, long areaId) {
        jdbc.update("INSERT INTO products (id, seller_id, title, category_id, area_id, price, description, audit_status, trade_status) "
                + "VALUES (?, 3, '字典测试商品', ?, ?, 9.00, '测试', 'APPROVED', 'ON_SALE')", id, categoryId, areaId);
    }

    @Test
    void anonymousIsSentToLogin() throws Exception {
        mvc.perform(get("/admin/category/list")).andExpect(status().isFound())
                .andExpect(redirectedUrl("/login?required=true"));
    }

    @Test
    void ordinaryUserIsForbidden() throws Exception {
        mvc.perform(get("/admin/category/list").session(session(3, Role.USER))).andExpect(status().isForbidden());
        mvc.perform(post("/admin/category/new").session(session(3, Role.USER)).with(csrf()).param("name", "越权分类"))
                .andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM categories WHERE name = '越权分类'", Integer.class)).isZero();
    }

    @Test
    void adminSeesBothTabsAndSeededRows() throws Exception {
        mvc.perform(get("/admin/category/list").session(session(2, Role.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/dictionary-list"))
                .andExpect(content().string(containsString("测试分类甲")))
                .andExpect(content().string(containsString("/admin/area/list")));
        mvc.perform(get("/admin/area/list").session(session(2, Role.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("测试区域甲")));
    }

    @Test
    void createsCategoryAndArea() throws Exception {
        MvcResult result = mvc.perform(post("/admin/category/new").session(session(2, Role.ADMIN))
                        .with(csrf()).param("name", " 测试分类乙 "))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/category/list"))
                .andReturn();
        assertThat(result.getFlashMap().get("successMessage")).isEqualTo("已新增分类「测试分类乙」。");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM categories WHERE name = '测试分类乙'", Integer.class)).isEqualTo(1);

        mvc.perform(post("/admin/area/new").session(session(2, Role.ADMIN)).with(csrf()).param("name", "测试区域乙"))
                .andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/admin/area/list"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM meeting_areas WHERE name = '测试区域乙'", Integer.class)).isEqualTo(1);
    }

    @Test
    void duplicateNameIsRejectedWithMessage() throws Exception {
        MvcResult result = mvc.perform(post("/admin/category/new").session(session(2, Role.ADMIN))
                        .with(csrf()).param("name", "测试分类甲"))
                .andExpect(status().is3xxRedirection()).andReturn();
        assertThat(result.getFlashMap().get("errorMessage")).isEqualTo("已有同名分类，请换一个名称");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM categories WHERE name = '测试分类甲'", Integer.class)).isEqualTo(1);
    }

    @Test
    void overlongNameIsRejected() throws Exception {
        String longName = "分".repeat(41);
        MvcResult result = mvc.perform(post("/admin/category/new").session(session(2, Role.ADMIN))
                        .with(csrf()).param("name", longName))
                .andExpect(status().is3xxRedirection()).andReturn();
        assertThat(result.getFlashMap().get("errorMessage")).isEqualTo("分类名称不能超过40字");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM categories WHERE name = ?", Integer.class, longName)).isZero();
    }

    @Test
    void renameWorksAndTrimIsApplied() throws Exception {
        mvc.perform(post("/admin/category/901/rename").session(session(2, Role.ADMIN))
                        .with(csrf()).param("name", "  二手教材  "))
                .andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/admin/category/list"));
        assertThat(jdbc.queryForObject("SELECT name FROM categories WHERE id = 901", String.class)).isEqualTo("二手教材");
    }

    @Test
    void disablingHidesItFromFrontAndBlocksPublishing() throws Exception {
        mvc.perform(post("/admin/category/901/disable").session(session(2, Role.ADMIN)).with(csrf()))
                .andExpect(status().is3xxRedirection());
        assertThat(dictionary.categories()).noneMatch(entry -> entry.id() == 901);
        assertThat(dictionary.areas()).anyMatch(entry -> entry.id() == 911);
        assertThat(products.lockEnabledDictionaries(901, 911)).isFalse();

        mvc.perform(post("/admin/category/901/enable").session(session(2, Role.ADMIN)).with(csrf()))
                .andExpect(status().is3xxRedirection());
        assertThat(dictionary.categories()).anyMatch(entry -> entry.id() == 901);
        assertThat(products.lockEnabledDictionaries(901, 911)).isTrue();
    }

    @Test
    void deletingUnusedItemWorks() throws Exception {
        MvcResult result = mvc.perform(post("/admin/area/911/delete").session(session(2, Role.ADMIN)).with(csrf()))
                .andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/admin/area/list")).andReturn();
        assertThat(result.getFlashMap().get("successMessage")).isEqualTo("已删除校园区域。");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM meeting_areas WHERE id = 911", Integer.class)).isZero();
    }

    @Test
    void deletingReferencedItemIsRejectedWithHint() throws Exception {
        product(555, 901, 911);
        MvcResult result = mvc.perform(post("/admin/category/901/delete").session(session(2, Role.ADMIN)).with(csrf()))
                .andExpect(status().is3xxRedirection()).andReturn();
        assertThat((String) result.getFlashMap().get("errorMessage")).contains("已被 1 件商品使用").contains("请改为停用");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM categories WHERE id = 901", Integer.class)).isEqualTo(1);
    }

    @Test
    void missingCsrfIsRejected() throws Exception {
        mvc.perform(post("/admin/category/new").session(session(2, Role.ADMIN)).param("name", "无令牌分类"))
                .andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM categories WHERE name = '无令牌分类'", Integer.class)).isZero();
    }
}
