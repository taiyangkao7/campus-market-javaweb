package com.campus.market;

import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("preview")
@Transactional
class MultiAccountIntegrationTest {
    static final String A = "/w/aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
    static final String B = "/w/bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb";
    static final String PASSWORD = "Campus-123456";
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder passwords;
    MockHttpSession browser;

    @BeforeEach
    void accounts() {
        browser = new MockHttpSession();
        String hash = passwords.encode(PASSWORD);
        jdbc.update("INSERT INTO users(account,password_hash,nickname,role) VALUES (?,?,?,'USER')", "workspace_alice", hash, "账号甲");
        jdbc.update("INSERT INTO users(account,password_hash,nickname,role) VALUES (?,?,?,'ADMIN')", "workspace_bob", hash, "账号乙");
    }

    @Test
    void ordinaryDocumentVisitsStartDifferentAccountContextsAndKeepQuery() throws Exception {
        String first = mvc.perform(get("/login").accept("text/html").session(browser))
                .andExpect(status().isFound()).andReturn().getResponse().getRedirectedUrl();
        String second = mvc.perform(get("/login").accept("text/html").session(browser))
                .andExpect(status().isFound()).andReturn().getResponse().getRedirectedUrl();
        assertThat(first).matches("/w/[a-f0-9]{32}/login").isNotEqualTo(second);
        mvc.perform(get("/product/list?keyword=book").accept("text/html").session(browser))
                .andExpect(status().isFound()).andExpect(header().string("Location", org.hamcrest.Matchers.endsWith("/product/list?keyword=book")));
    }

    @Test
    void twoAccountsShareBrowserCookieButKeepIdentityAndRolesSeparate() throws Exception {
        String anonymousId = browser.getId();
        login(A, "workspace_alice");
        String authenticatedId = browser.getId();
        assertThat(authenticatedId).isNotEqualTo(anonymousId);
        login(B, "workspace_bob");
        assertThat(browser.getId()).isEqualTo(authenticatedId);
        profile(A, "workspace_alice");
        profile(B, "workspace_bob");
        mvc.perform(get(A + "/admin/user/list").session(browser)).andExpect(status().isForbidden());
        mvc.perform(get(B + "/admin/user/list").session(browser)).andExpect(status().isOk());
    }

    @Test
    void loggingInAnotherAccountPreservesAnOpenFormAndItsOwner() throws Exception {
        login(A, "workspace_alice");
        String formToken = csrf(A + "/user/profile");
        login(B, "workspace_bob");
        mvc.perform(post(A + "/user/profile").session(browser).contentType("application/x-www-form-urlencoded")
                        .param("nickname", "甲的资料").param("_csrf", formToken))
                .andExpect(status().isFound()).andExpect(redirectedUrl(A + "/user/profile"));
        assertThat(jdbc.queryForObject("SELECT nickname FROM users WHERE account='workspace_alice'", String.class)).isEqualTo("甲的资料");
        assertThat(jdbc.queryForObject("SELECT nickname FROM users WHERE account='workspace_bob'", String.class)).isEqualTo("账号乙");
    }

    @Test
    void logoutOnlyAffectsItsAccountAndOtherOpenFormsRemainValid() throws Exception {
        login(A, "workspace_alice");
        login(B, "workspace_bob");
        String formToken = csrf(B + "/user/profile");
        logout(A);
        mvc.perform(get(A + "/api/session").session(browser)).andExpect(status().isUnauthorized());
        profile(B, "workspace_bob");
        mvc.perform(post(B + "/user/profile").session(browser).contentType("application/x-www-form-urlencoded")
                        .param("nickname", "乙仍可编辑").param("_csrf", formToken))
                .andExpect(status().isFound());
        assertThat(browser.isInvalid()).isFalse();
    }

    @Test
    void csrfFromAnotherAccountCannotAuthorizeAMutation() throws Exception {
        login(A, "workspace_alice");
        login(B, "workspace_bob");
        String wrongToken = csrf(A + "/user/profile");
        mvc.perform(post(B + "/user/profile").session(browser).contentType("application/x-www-form-urlencoded")
                        .param("nickname", "不应写入").param("_csrf", wrongToken))
                .andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT nickname FROM users WHERE account='workspace_bob'", String.class)).isEqualTo("账号乙");
    }

    @Test
    void contextUrlDoesNotAuthenticateAnotherBrowser() throws Exception {
        login(A, "workspace_alice");
        mvc.perform(get(A + "/api/session")).andExpect(status().isUnauthorized());
        mvc.perform(get(A + "/api/session").session(new MockHttpSession())).andExpect(status().isUnauthorized());
        profile(A, "workspace_alice");
    }

    @Test
    void disablingOneAccountRetainsTheOtherAccount() throws Exception {
        login(A, "workspace_alice");
        login(B, "workspace_bob");
        jdbc.update("UPDATE users SET enabled=FALSE WHERE account='workspace_alice'");
        mvc.perform(get(A + "/api/session").session(browser)).andExpect(status().isUnauthorized());
        profile(B, "workspace_bob");
    }

    @Test
    void credentialChangesStillInvalidateEveryLoginOfThatAccount() throws Exception {
        login(A, "workspace_alice");
        login(B, "workspace_alice");
        jdbc.update("UPDATE users SET credential_version=credential_version+1 WHERE account='workspace_alice'");
        mvc.perform(get(A + "/api/session").session(browser)).andExpect(status().isUnauthorized());
        mvc.perform(get(B + "/api/session").session(browser)).andExpect(status().isUnauthorized());
    }

    @Test
    void navigationAssetsFormsAndNewAccountEntryUseTheRightContext() throws Exception {
        login(A, "workspace_alice");
        mvc.perform(get(A + "/user/center").session(browser))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("href=\"" + A + "/user/profile\"")))
                .andExpect(content().string(containsString("action=\"" + A + "/auth/logout\"")))
                .andExpect(content().string(containsString("content=\"" + A + "/\"")))
                .andExpect(content().string(containsString("href=\"/login\" target=\"_blank\" rel=\"noopener\"")));
        mvc.perform(get(A + "/css/app.css").session(browser)).andExpect(status().isOk());
        mvc.perform(get("/w/not-a-context/login")).andExpect(status().isNotFound());
    }

    private void login(String context, String account) throws Exception {
        String token = csrf(context + "/login");
        mvc.perform(post(context + "/auth/login").session(browser).contentType("application/x-www-form-urlencoded")
                        .param("account", account).param("password", PASSWORD).param("_csrf", token))
                .andExpect(status().isFound()).andExpect(redirectedUrl(context + "/user/center"));
    }

    private String csrf(String path) throws Exception {
        MvcResult page = mvc.perform(get(path).session(browser)).andExpect(status().isOk()).andReturn();
        var matcher = Pattern.compile("name=\"_csrf\"[^>]*value=\"([^\"]+)\"").matcher(page.getResponse().getContentAsString());
        assertThat(matcher.find()).as("CSRF input on %s", path).isTrue();
        return matcher.group(1);
    }

    private void profile(String context, String account) throws Exception {
        mvc.perform(get(context + "/api/user/profile").session(browser))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.account").value(account));
    }

    private void logout(String context) throws Exception {
        String token = csrf(context + "/user/center");
        mvc.perform(post(context + "/auth/logout").session(browser).contentType("application/x-www-form-urlencoded")
                        .param("_csrf", token)).andExpect(status().isFound());
    }
}
