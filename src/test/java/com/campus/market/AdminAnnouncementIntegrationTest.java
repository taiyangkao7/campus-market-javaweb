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

/** 成员C：后台公告管理。 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:admin_ann_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("preview")
class AdminAnnouncementIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void seed() {
        jdbc.update("DELETE FROM announcements");
        jdbc.update("DELETE FROM users");
        jdbc.update("INSERT INTO users (id, account, password_hash, nickname, role, enabled) VALUES "
                + "(1, 'admin', 'x', '管理员', 'ADMIN', TRUE), (2, 'user', 'x', '同学', 'USER', TRUE)");
    }

    MockHttpSession session(long id, Role role) {
        MockHttpSession s = new MockHttpSession();
        s.setAttribute(SessionKeys.CURRENT_USER, new SessionUser(id, "nick", role));
        return s;
    }

    @Test
    void dismissalFollowsTheAccountAndOnlyAppliesToTheSelectedAnnouncement() throws Exception {
        jdbc.update("""
                INSERT INTO announcements (id, title, content, status, published_at) VALUES
                  (1, '较早公告', '内容', 'PUBLISHED', '2020-01-01 10:00:00'),
                  (2, '最新公告', '内容', 'PUBLISHED', '2020-01-02 10:00:00')
                """);
        var reader = session(2, Role.USER);
        mvc.perform(get("/").session(reader))
                .andExpect(content().string(containsString("action=\"/announcement/2/dismiss\"")));
        mvc.perform(post("/announcement/2/dismiss").session(reader)).andExpect(status().isForbidden());
        mvc.perform(post("/announcement/2/dismiss").with(csrf()))
                .andExpect(redirectedUrl("/login?required=true"));
        for (int retry = 0; retry < 2; retry++) {
            mvc.perform(post("/announcement/2/dismiss").session(reader).with(csrf())
                            .param("fromProducts", "true").param("userId", "1"))
                    .andExpect(redirectedUrl("/product/list"));
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM announcement_dismissals WHERE user_id = 2", Long.class))
                .isEqualTo(1);
        mvc.perform(get("/").session(session(2, Role.USER)))
                .andExpect(content().string(not(containsString("id=\"announcementModal\""))));
        mvc.perform(get("/product/list").session(session(2, Role.USER)))
                .andExpect(content().string(not(containsString("id=\"announcementModal\""))));
        mvc.perform(get("/").session(session(1, Role.ADMIN)))
                .andExpect(content().string(containsString("action=\"/announcement/2/dismiss\"")));
        mvc.perform(get("/announcement/detail/2").session(reader)).andExpect(status().isOk());

        jdbc.update("""
                INSERT INTO announcements (id, title, content, status, published_at)
                VALUES (3, '另一条新公告', '内容', 'PUBLISHED', '2020-01-03 10:00:00')
                """);
        mvc.perform(get("/").session(reader))
                .andExpect(content().string(containsString("action=\"/announcement/3/dismiss\"")));
    }

    @Test
    void adminSeesAnnouncementList() throws Exception {
        jdbc.update("INSERT INTO announcements (id, title, content, status) VALUES (1, '草稿公告', '内容', 'DRAFT')");
        mvc.perform(get("/admin/announcement/list").session(session(1, Role.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/announcement-list"))
                .andExpect(content().string(containsString("草稿公告")));
    }

    @Test
    void createSavesAsDraftAndIsNotPubliclyVisible() throws Exception {
        mvc.perform(post("/admin/announcement/new").session(session(1, Role.ADMIN)).with(csrf())
                        .param("title", "新公告").param("content", "新生入学提醒"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/announcement/list"));
        var row = jdbc.queryForMap("SELECT id, status FROM announcements WHERE title = '新公告'");
        assertThat(row.get("status")).isEqualTo("DRAFT");
        mvc.perform(get("/announcement/list"))
                .andExpect(content().string(not(containsString("新生入学提醒"))));
    }

    @Test
    void publishMakesItVisibleAndUnpublishHidesIt() throws Exception {
        jdbc.update("INSERT INTO announcements (id, title, content, status) VALUES (1, '待发布', '内容', 'DRAFT')");
        mvc.perform(post("/admin/announcement/1/publish").session(session(1, Role.ADMIN)).with(csrf()))
                .andExpect(status().is3xxRedirection());
        assertThat(jdbc.queryForObject("SELECT status FROM announcements WHERE id = 1", String.class)).isEqualTo("PUBLISHED");
        mvc.perform(get("/announcement/list")).andExpect(content().string(containsString("待发布")));

        mvc.perform(post("/admin/announcement/1/unpublish").session(session(1, Role.ADMIN)).with(csrf()))
                .andExpect(status().is3xxRedirection());
        assertThat(jdbc.queryForObject("SELECT status FROM announcements WHERE id = 1", String.class)).isEqualTo("DRAFT");
        mvc.perform(get("/announcement/list")).andExpect(content().string(not(containsString("待发布"))));
    }

    @Test
    void editUpdatesTitleAndContent() throws Exception {
        jdbc.update("INSERT INTO announcements (id, title, content, status) VALUES (1, '旧标题', '旧内容', 'DRAFT')");
        mvc.perform(post("/admin/announcement/1/edit").session(session(1, Role.ADMIN)).with(csrf())
                        .param("title", "新标题").param("content", "新内容"))
                .andExpect(status().is3xxRedirection());
        var row = jdbc.queryForMap("SELECT title, content FROM announcements WHERE id = 1");
        assertThat(row.get("title")).isEqualTo("新标题");
        assertThat(row.get("content")).isEqualTo("新内容");
    }

    @Test
    void deleteRemovesAnnouncement() throws Exception {
        jdbc.update("INSERT INTO announcements (id, title, content, status) VALUES (1, '要删的', '内容', 'DRAFT')");
        mvc.perform(post("/admin/announcement/1/delete").session(session(1, Role.ADMIN)).with(csrf()))
                .andExpect(status().is3xxRedirection());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM announcements", Long.class)).isZero();
    }

    @Test
    void blankTitleIsRejected() throws Exception {
        mvc.perform(post("/admin/announcement/new").session(session(1, Role.ADMIN)).with(csrf())
                        .param("title", "   ").param("content", "内容"))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/announcement-form"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM announcements", Long.class)).isZero();
    }

    @Test
    void ordinaryUserCannotReachAdminAnnouncement() throws Exception {
        mvc.perform(get("/admin/announcement/list").session(session(2, Role.USER)))
                .andExpect(status().isForbidden());
    }

    @Test
    void anonymousIsRedirectedToLogin() throws Exception {
        mvc.perform(get("/admin/announcement/list"))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/login?required=true"));
    }
}
