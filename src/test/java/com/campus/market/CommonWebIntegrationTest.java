package com.campus.market;

import java.util.Map;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import com.campus.market.common.api.ApiResponse;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.auth.PublicEndpoint;
import com.campus.market.common.auth.SessionKeys;
import com.campus.market.common.auth.SessionManager;
import com.campus.market.common.auth.SessionUser;
import com.campus.market.common.exception.BusinessException;
import com.campus.market.common.status.Role;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("preview")
@Import(CommonWebIntegrationTest.TestRoutes.class)
class CommonWebIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired SessionManager sessions;

    @BeforeEach
    void users() {
        jdbc.update("DELETE FROM users");
        jdbc.update("INSERT INTO users (id, account, password_hash, nickname, role, enabled) VALUES (1, 'user', 'test-only', '测试同学', 'USER', TRUE), (2, 'admin', 'test-only', '管理员', 'ADMIN', TRUE), (3, 'disabled', 'test-only', '停用同学', 'USER', FALSE)");
    }

    @Test
    void homeRendersLayoutAndDatabaseCategories() throws Exception {
        mvc.perform(get("/")).andExpect(status().isOk()).andExpect(view().name("home"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("教材书籍")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("csrf-token")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("工程预览环境")));
    }

    @Test
    void dictionariesComeFromJdbcAndExcludeDisabledEntries() throws Exception {
        jdbc.update("INSERT INTO categories (id, name, enabled) VALUES (99, '隐藏分类', FALSE)");
        try {
            mvc.perform(get("/api/public/dictionaries")).andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(0))
                    .andExpect(jsonPath("$.data.categories.length()").value(4))
                    .andExpect(jsonPath("$.data.areas.length()").value(2));
        } finally { jdbc.update("DELETE FROM categories WHERE id = 99"); }
    }

    @Test
    void browserGetsLoginPromptAndApiGets401() throws Exception {
        mvc.perform(get("/user/center")).andExpect(status().isFound()).andExpect(redirectedUrl("/login?required=true"));
        mvc.perform(get("/api/session")).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value(40100));
        mvc.perform(get("/login?required=true")).andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("你尚未登录，或会话已过期")));
    }

    @Test
    void newControllerIsProtectedByDefault() throws Exception {
        mvc.perform(get("/api/test/protected")).andExpect(status().isUnauthorized());
    }

    @Test
    void identityIsRefreshedFromDatabaseAndDoesNotExposeSecrets() throws Exception {
        mvc.perform(get("/api/session").session(session(1, Role.USER)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.nickname").value("测试同学"))
                .andExpect(jsonPath("$.data.password_hash").doesNotExist())
                .andExpect(jsonPath("$.data.contact").doesNotExist());
        mvc.perform(get("/user/center").session(session(1, Role.USER))).andExpect(status().isOk());
    }

    @Test
    void disabledOrDeletedUsersLoseTheirSession() throws Exception {
        MockHttpSession disabled = session(3, Role.USER);
        mvc.perform(get("/api/session").session(disabled)).andExpect(status().isUnauthorized());
        assertThat(disabled.isInvalid()).isTrue();
        mvc.perform(get("/api/session").session(session(999, Role.USER))).andExpect(status().isUnauthorized());
    }

    @Test
    void staleAdminRoleCannotBypassDatabaseRole() throws Exception {
        mvc.perform(get("/api/admin/test").session(session(1, Role.ADMIN)))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value(40300));
        mvc.perform(get("/api/admin/test").session(session(2, Role.USER)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0));
        mvc.perform(get("/admin/test").session(session(1, Role.USER)))
                .andExpect(status().isForbidden()).andExpect(view().name("error/status"));
    }

    @Test
    void csrfIsRequiredEvenOnPublicWriteEndpoints() throws Exception {
        mvc.perform(post("/api/test/validate").contentType("application/json").content("{\"title\":\"有效\"}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value(40301));
        mvc.perform(post("/api/test/validate").with(csrf()).contentType("application/json").content("{\"title\":\"有效\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0));
        mvc.perform(post("/api/test/validate").with(csrf().useInvalidToken()).contentType("application/json").content("{}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void fieldValidationAndBadJsonUseSameErrorFormat() throws Exception {
        mvc.perform(post("/api/test/validate").with(csrf()).contentType("application/json").content("{\"title\":\"\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(40000))
                .andExpect(jsonPath("$.data.fieldErrors.title").value("标题不能为空"));
        mvc.perform(post("/api/test/validate").with(csrf()).contentType("application/json").content("{"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(40000));
        mvc.perform(get("/api/test/number?value=no"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(40000));
    }

    @Test
    void businessAndUnexpectedErrorsKeepHttpSemanticsAndHideDetails() throws Exception {
        mvc.perform(get("/api/test/conflict")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value(40900));
        mvc.perform(get("/api/test/failure")).andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value(50000))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("secret-detail"))));
    }

    @Test
    void missingResourcesUseHtmlOrJsonAsRequested() throws Exception {
        mvc.perform(get("/missing-page")).andExpect(status().isNotFound()).andExpect(view().name("error/status"));
        mvc.perform(get("/api/missing")).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value(40400));
        mvc.perform(get("/missing-page").accept("application/json"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value(40400));
    }

    @Test
    void wrongMethodAndMediaTypeAreReported() throws Exception {
        mvc.perform(post("/api/public/dictionaries").with(csrf())).andExpect(status().isMethodNotAllowed()).andExpect(jsonPath("$.code").value(40500));
        mvc.perform(post("/api/test/validate").with(csrf()).contentType("text/plain").content("hello"))
                .andExpect(status().isUnsupportedMediaType()).andExpect(jsonPath("$.code").value(41500));
    }

    @Test
    void establishingAndEndingSessionRotatesThenInvalidatesId() {
        var request = new org.springframework.mock.web.MockHttpServletRequest();
        String oldId = request.getSession().getId();
        sessions.establish(request, new SessionUser(1, "测试同学", Role.USER));
        assertThat(request.getSession().getId()).isNotEqualTo(oldId);
        assertThat(sessions.require(request).id()).isEqualTo(1);
        sessions.invalidate(request);
        assertThat(sessions.current(request)).isNull();
    }

    private MockHttpSession session(long id, Role role) {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(SessionKeys.CURRENT_USER, new SessionUser(id, "旧昵称", role));
        return session;
    }

    // 测试专用路由不会进入发布 JAR。
    @RestController
    static class TestRoutes {
        record Input(@NotBlank(message = "标题不能为空") String title) { }
        @GetMapping("/api/test/protected") ApiResponse<String> protectedRoute() { return ApiResponse.success("ok"); }
        @PublicEndpoint @GetMapping({"/api/admin/test", "/admin/test"}) ApiResponse<String> admin() { return ApiResponse.success("ok"); }
        @PublicEndpoint @PostMapping("/api/test/validate") ApiResponse<Input> validate(@Valid @RequestBody Input input) { return ApiResponse.success(input); }
        @PublicEndpoint @GetMapping("/api/test/number") ApiResponse<Integer> number(@RequestParam int value) { return ApiResponse.success(value); }
        @PublicEndpoint @GetMapping("/api/test/conflict") void conflict() { throw new BusinessException(ErrorCode.STATE_CONFLICT); }
        @PublicEndpoint @GetMapping("/api/test/failure") void failure() { throw new IllegalStateException("secret-detail"); }
    }
}
