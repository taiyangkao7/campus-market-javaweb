package com.campus.market;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import jakarta.servlet.http.HttpSession;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.auth.SessionKeys;
import com.campus.market.common.auth.SessionUser;
import com.campus.market.common.exception.BusinessException;
import com.campus.market.module.user.dto.RegisterForm;
import com.campus.market.module.user.service.UserAccountService;

import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("preview")
class UserAccountIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder passwords;
    @Autowired HttpSessionCsrfTokenRepository csrfTokens;
    @Autowired UserAccountService accounts;
    static final String PASSWORD = "Campus-123456";

    @BeforeEach
    void clearUsers() { jdbc.update("DELETE FROM users"); }

    @Test
    void registerHashesPasswordNormalizesAccountAndNeverReflectsSecrets() throws Exception {
        mvc.perform(register(" Campus_A ", PASSWORD).param("contact", "  private@example.test  "))
                .andExpect(status().isFound()).andExpect(redirectedUrl("/login"));
        var row = jdbc.queryForMap("SELECT account, password_hash, nickname, contact, role, enabled FROM users");
        assertThat(row.get("ACCOUNT")).isEqualTo("campus_a");
        String hash = (String) row.get("PASSWORD_HASH");
        assertThat(hash).startsWith("$2").isNotEqualTo(PASSWORD);
        assertThat(passwords.matches(PASSWORD, hash)).isTrue();
        assertThat(row.get("ROLE")).isEqualTo("USER");
        assertThat(row.get("CONTACT")).isEqualTo("private@example.test");
        mvc.perform(register("campus_b", PASSWORD)).andExpect(status().isFound());
        assertThat(jdbc.queryForList("SELECT password_hash FROM users", String.class)).doesNotHaveDuplicates();
    }

    @Test
    void duplicateAccountShowsFieldErrorAndDatabaseUniqueConstraintRemains() throws Exception {
        mvc.perform(register("campus_a", PASSWORD)).andExpect(status().isFound());
        mvc.perform(register("CAMPUS_A", PASSWORD)).andExpect(status().isConflict())
                .andExpect(content().string(containsString("账号已被使用")))
                .andExpect(content().string(not(containsString(PASSWORD))));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users", Long.class)).isEqualTo(1);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO users (account, password_hash, nickname) VALUES ('campus_a', 'test', '重复')"))
                .isInstanceOf(DuplicateKeyException.class);
    }

    @Test
    void concurrentRegistrationsCreateExactlyOneAccount() throws Exception {
        var gate = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var attempts = new ArrayList<java.util.concurrent.Future<String>>();
            for (int i = 0; i < 2; i++) {
                attempts.add(executor.submit(() -> {
                    gate.await();
                    try { accounts.register(form("same_account", PASSWORD)); return "created"; }
                    catch (BusinessException failure) {
                        assertThat(failure.error()).isEqualTo(ErrorCode.STATE_CONFLICT);
                        return "duplicate";
                    }
                }));
            }
            gate.countDown();
            List<String> results = new ArrayList<>();
            for (var attempt : attempts) { results.add(attempt.get(5, TimeUnit.SECONDS)); }
            assertThat(results).containsExactlyInAnyOrder("created", "duplicate");
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE account = 'same_account'", Long.class)).isEqualTo(1);
    }

    @Test
    void requiredFieldsAccountFormatAndPasswordConfirmationAreValidated() throws Exception {
        mvc.perform(post("/auth/register").with(csrf()).contentType("application/x-www-form-urlencoded").accept("application/json"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(40000))
                .andExpect(jsonPath("$.data.fieldErrors.account").exists())
                .andExpect(jsonPath("$.data.fieldErrors.nickname").exists())
                .andExpect(jsonPath("$.data.fieldErrors.password").exists());
        mvc.perform(register("bad account", PASSWORD)).andExpect(status().isBadRequest());
        mvc.perform(register("valid_account", PASSWORD).param("confirmPassword", "Other-1234"))
                .andExpect(status().isBadRequest()).andExpect(content().string(containsString("两次输入的密码不一致")))
                .andExpect(content().string(not(containsString(PASSWORD))));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users", Long.class)).isZero();
    }

    @Test
    void bcryptUtf8ByteBoundaryIsCheckedBeforeHashingAndOnLogin() throws Exception {
        mvc.perform(register("too_short", "1234567")).andExpect(status().isBadRequest());
        mvc.perform(register("ascii_long", "x".repeat(73))).andExpect(status().isBadRequest());
        mvc.perform(register("chinese_long", "密".repeat(25))).andExpect(status().isBadRequest());
        mvc.perform(register("null_byte", "password\u0000evil")).andExpect(status().isBadRequest());
        mvc.perform(register("ascii_limit", "x".repeat(72))).andExpect(status().isFound());
        mvc.perform(register("chinese_limit", "密".repeat(24))).andExpect(status().isFound());
        mvc.perform(login("chinese_limit", "密".repeat(25))).andExpect(status().isBadRequest());
        mvc.perform(login("chinese_limit", "密".repeat(24))).andExpect(status().isFound());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users", Long.class)).isEqualTo(2);
    }

    @Test
    void registrationCannotSetRoleEnabledOrIdentity() throws Exception {
        for (String field : List.of("role", "enabled", "id", "userId")) {
            mvc.perform(register("new_member", PASSWORD).param(field, field.equals("role") ? "ADMIN" : "1"))
                    .andExpect(status().isBadRequest());
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users", Long.class)).isZero();
    }

    @Test
    void validLoginRotatesSessionAndCsrfThenLogoutRevokesIdentity() throws Exception {
        mvc.perform(register("campus_a", PASSWORD));
        MvcResult loginPage = mvc.perform(get("/login")).andExpect(status().isOk()).andReturn();
        MockHttpSession anonymous = (MockHttpSession) loginPage.getRequest().getSession(false);
        String oldId = anonymous.getId();
        CsrfToken oldToken = csrfTokens.loadToken(loginPage.getRequest());
        String browserToken = ((CsrfToken) loginPage.getRequest().getAttribute("_csrf")).getToken();
        var authenticated = mvc.perform(login("CAMPUS_A", PASSWORD).session(anonymous)).andExpect(status().isFound())
                .andExpect(redirectedUrl("/user/center")).andReturn();
        MockHttpSession session = (MockHttpSession) authenticated.getRequest().getSession(false);
        assertThat(session.getId()).isNotEqualTo(oldId);
        assertThat(session.getAttribute(SessionKeys.CURRENT_USER)).isInstanceOf(SessionUser.class);
        var profilePage = mvc.perform(get("/user/profile").session(session)).andExpect(status().isOk()).andReturn();
        CsrfToken newToken = csrfTokens.loadToken(profilePage.getRequest());
        assertThat(newToken.getToken()).isNotEqualTo(oldToken.getToken());
        mvc.perform(post("/user/profile").session(session).param("nickname", "伪造").param("_csrf", browserToken))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/session").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.nickname").value("新同学"))
                .andExpect(jsonPath("$.data.contact").doesNotExist()).andExpect(jsonPath("$.data.passwordHash").doesNotExist());
        mvc.perform(post("/auth/logout").session(session).with(csrf())).andExpect(status().isFound()).andExpect(redirectedUrl("/login"));
        assertThat(session.isInvalid()).isTrue();
        mvc.perform(get("/api/user/profile")).andExpect(status().isUnauthorized());
    }

    @Test
    void badPasswordMissingAccountAndDisabledAccountHaveSameFailure() throws Exception {
        mvc.perform(register("campus_a", PASSWORD));
        mvc.perform(login("campus_a", "Wrong-1234").accept("application/json"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value(40101))
                .andExpect(jsonPath("$.message").value("账号或密码错误，请重新输入"));
        mvc.perform(login("unknown_member", PASSWORD).accept("application/json"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value(40101));
        jdbc.update("UPDATE users SET enabled = FALSE WHERE account = 'campus_a'");
        MvcResult failed = mvc.perform(login("campus_a", PASSWORD).accept("application/json"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value(40101)).andReturn();
        HttpSession session = failed.getRequest().getSession(false);
        assertThat(session == null ? null : session.getAttribute(SessionKeys.CURRENT_USER)).isNull();
    }

    @Test
    void disabledAccountLosesExistingSessionAndCannotModifyProfile() throws Exception {
        MockHttpSession session = registerAndLogin("campus_a");
        jdbc.update("UPDATE users SET enabled = FALSE WHERE account = 'campus_a'");
        mvc.perform(post("/user/profile").session(session).with(csrf()).contentType("application/x-www-form-urlencoded")
                        .param("nickname", "被停用后的修改").accept("application/json"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value(40100));
        assertThat(session.isInvalid()).isTrue();
        assertThat(jdbc.queryForObject("SELECT nickname FROM users WHERE account = 'campus_a'", String.class)).isEqualTo("新同学");
    }

    @Test
    void profileUpdateChangesOnlyCurrentNicknameAndContact() throws Exception {
        MockHttpSession alice = registerAndLogin("alice_campus");
        mvc.perform(register("bob_campus", PASSWORD).param("contact", "bob-private"));
        mvc.perform(post("/user/profile").session(alice).with(csrf()).contentType("application/x-www-form-urlencoded")
                        .param("nickname", "  新昵称  ").param("contact", "  alice-private  "))
                .andExpect(status().isFound()).andExpect(redirectedUrl("/user/profile"));
        mvc.perform(get("/api/user/profile").session(alice)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.account").value("alice_campus"))
                .andExpect(jsonPath("$.data.nickname").value("新昵称"))
                .andExpect(jsonPath("$.data.contact").value("alice-private"))
                .andExpect(jsonPath("$.data.createdAt", endsWith("+08:00")))
                .andExpect(jsonPath("$.data.password_hash").doesNotExist()).andExpect(jsonPath("$.data.role").doesNotExist());
        mvc.perform(get("/api/session").session(alice)).andExpect(jsonPath("$.data.nickname").value("新昵称"));
        assertThat(jdbc.queryForObject("SELECT contact FROM users WHERE account = 'bob_campus'", String.class)).isEqualTo("bob-private");
        mvc.perform(post("/user/profile").session(alice).with(csrf()).contentType("application/x-www-form-urlencoded")
                        .param("nickname", "新昵称").param("contact", " ")).andExpect(status().isFound());
        assertThat(jdbc.queryForObject("SELECT contact FROM users WHERE account = 'alice_campus'", String.class)).isNull();
    }

    @Test
    void profileRejectsMassAssignmentAndNeverReadsAnotherPersonsContact() throws Exception {
        MockHttpSession alice = registerAndLogin("alice_campus");
        mvc.perform(register("bob_campus", PASSWORD).param("contact", "bob-secret"));
        Long bobId = jdbc.queryForObject("SELECT id FROM users WHERE account = 'bob_campus'", Long.class);
        for (String field : List.of("userId", "id", "role", "account", "enabled", "password_hash")) {
            mvc.perform(post("/user/profile").session(alice).with(csrf()).contentType("application/x-www-form-urlencoded")
                            .param("nickname", "不应保存").param(field, field.equals("role") ? "ADMIN" : bobId.toString()))
                    .andExpect(status().isBadRequest());
        }
        assertThat(jdbc.queryForObject("SELECT nickname FROM users WHERE account = 'alice_campus'", String.class)).isEqualTo("新同学");
        mvc.perform(get("/api/user/profile").session(alice).param("userId", bobId.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.account").value("alice_campus"))
                .andExpect(content().string(not(containsString("bob-secret"))));
        mvc.perform(get("/api/user/profile/" + bobId).session(alice)).andExpect(status().isNotFound());
        mvc.perform(get("/api/user/profile")).andExpect(status().isUnauthorized());
        mvc.perform(get("/").session(alice)).andExpect(content().string(not(containsString("bob-secret"))));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE role = 'ADMIN'", Long.class)).isZero();
    }

    @Test
    void profileValidationPreservesSafeInputAndEscapesMarkup() throws Exception {
        MockHttpSession session = registerAndLogin("campus_a");
        mvc.perform(post("/user/profile").session(session).with(csrf()).contentType("application/x-www-form-urlencoded")
                        .param("nickname", " ").param("contact", "x".repeat(121)))
                .andExpect(status().isBadRequest()).andExpect(content().string(containsString("请输入昵称")))
                .andExpect(content().string(containsString("联系方式不能超过")));
        mvc.perform(post("/user/profile").session(session).with(csrf()).contentType("application/x-www-form-urlencoded")
                        .param("nickname", "<script>alert(1)</script>").param("contact", "mail@example.test"))
                .andExpect(status().isFound());
        mvc.perform(get("/user/center").session(session)).andExpect(status().isOk())
                .andExpect(content().string(not(containsString("<script>alert(1)</script>"))))
                .andExpect(content().string(containsString("&lt;script&gt;")));
        mvc.perform(post("/user/profile").session(session).with(csrf()).contentType("application/x-www-form-urlencoded")
                        .param("nickname", "🌿同学")).andExpect(status().isFound());
        mvc.perform(get("/user/center").session(session)).andExpect(status().isOk())
                .andExpect(content().string(not(containsString("\uFFFD"))));
    }

    @Test
    void allMutationsNeedCsrfAndGetLogoutDoesNotLogOut() throws Exception {
        mvc.perform(post("/auth/register").contentType("application/x-www-form-urlencoded")).andExpect(status().isForbidden());
        mvc.perform(post("/auth/login").contentType("application/x-www-form-urlencoded")).andExpect(status().isForbidden());
        MockHttpSession session = registerAndLogin("campus_a");
        mvc.perform(post("/user/profile").session(session).contentType("application/x-www-form-urlencoded").param("nickname", "CSRF"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/auth/logout").session(session)).andExpect(status().isForbidden());
        mvc.perform(post("/auth/logout").session(session).with(csrf().useInvalidToken())).andExpect(status().isForbidden());
        mvc.perform(get("/auth/logout").session(session)).andExpect(status().isMethodNotAllowed());
        mvc.perform(get("/api/session").session(session)).andExpect(status().isOk());
    }

    @Test
    void personalCenterLinksAreProtectedAndDoNotInventBusinessRecords() throws Exception {
        MockHttpSession session = registerAndLogin("campus_a");
        mvc.perform(get("/user/center").session(session)).andExpect(status().isOk())
                .andExpect(content().string(containsString("编辑资料")))
                .andExpect(content().string(containsString("我的评价")));
        for (String route : List.of("products", "favorites", "wanted", "orders", "reviews")) {
            mvc.perform(get("/user/" + route)).andExpect(status().isFound()).andExpect(redirectedUrl("/login?required=true"));
            String expected = switch (route) {
                case "favorites" -> "还没有收藏好物";
                case "products" -> "还没有发布商品";
                case "wanted" -> "还没有求购记录";
                case "orders" -> "还没有订单";
                default -> "还没有评价";
            };
            mvc.perform(get("/user/" + route).session(session)).andExpect(status().isOk())
                    .andExpect(content().string(containsString(expected)));
        }
        mvc.perform(get("/user/profile")).andExpect(status().isFound());
    }

    @Test
    void profileValuesCannotBeSuppliedThroughHttpHeaders() throws Exception {
        MockHttpSession session = registerAndLogin("campus_a");
        mvc.perform(post("/user/profile").session(session).with(csrf()).contentType("application/x-www-form-urlencoded")
                        .header("nickname", "请求头中的昵称").param("contact", ""))
                .andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT nickname FROM users WHERE account = 'campus_a'", String.class)).isEqualTo("新同学");
    }

    private MockHttpServletRequestBuilder register(String account, String password) {
        return post("/auth/register").with(csrf()).contentType("application/x-www-form-urlencoded")
                .param("account", account).param("password", password).param("confirmPassword", password).param("nickname", "新同学");
    }
    private MockHttpServletRequestBuilder login(String account, String password) {
        return post("/auth/login").with(csrf()).contentType("application/x-www-form-urlencoded").param("account", account).param("password", password);
    }
    private MockHttpSession registerAndLogin(String account) throws Exception {
        mvc.perform(register(account, PASSWORD)).andExpect(status().isFound());
        return (MockHttpSession) mvc.perform(login(account, PASSWORD)).andExpect(status().isFound()).andReturn().getRequest().getSession(false);
    }
    private RegisterForm form(String account, String password) {
        RegisterForm form = new RegisterForm();
        form.setAccount(account); form.setPassword(password); form.setConfirmPassword(password); form.setNickname("并发同学");
        return form;
    }
}
