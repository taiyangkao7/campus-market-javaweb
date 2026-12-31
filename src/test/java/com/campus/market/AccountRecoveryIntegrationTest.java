package com.campus.market;

import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import com.campus.market.common.auth.*;
import com.campus.market.common.exception.BusinessException;
import com.campus.market.module.user.dto.*;
import com.campus.market.module.user.service.*;
import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

@SpringBootTest(properties="spring.datasource.url=jdbc:h2:mem:recovery_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc @ActiveProfiles("preview")
class AccountRecoveryIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserAccountService accounts;
    @Autowired AccountRecoveryService recovery;
    @Autowired PasswordEncoder passwords;
    @Autowired OwnProfileService profiles;
    static final String OLD="Campus-old-123",NEW="Campus-new-456";
    String code;
    @BeforeEach void fixture() {
        jdbc.update("DELETE FROM users");
        var form=new RegisterForm(); form.setAccount("recovery_user"); form.setNickname("找回同学");
        form.setPassword(OLD); form.setConfirmPassword(OLD); code=accounts.register(form);
    }
    RecoveryForm resetForm(String account,String token) { var form=new RecoveryForm(); form.setAccount(account); form.setRecoveryCode(token); form.setPassword(NEW); form.setConfirmPassword(NEW); return form; }
    SessionUser actor(String password) { var login=new LoginForm(); login.setAccount("recovery_user"); login.setPassword(password); return accounts.authenticate(login); }
    MockHttpSession session(SessionUser actor) { var session=new MockHttpSession(); session.setAttribute(SessionKeys.CURRENT_USER,actor); return session; }
    RecoveryIssueForm issue(String password) { var form=new RecoveryIssueForm(); form.setPassword(password); return form; }
    org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder reset(String account,String token) {
        return post("/auth/reset-password").with(csrf()).contentType("application/x-www-form-urlencoded")
                .param("account",account).param("recoveryCode",token).param("password",NEW).param("confirmPassword",NEW);
    }
    @Test void registrationProvidesOneTimeCodeAndStoresOnlyDigest() throws Exception {
        assertThat(code).matches("[A-Za-z0-9_-]{43}");
        assertThat(jdbc.queryForObject("SELECT recovery_code_hash FROM users",String.class)).hasSize(64).isNotEqualTo(code);
        assertThat(jdbc.queryForObject("SELECT recovery_code_expires_at > CURRENT_TIMESTAMP FROM users",Boolean.class)).isTrue();
        var registered=mvc.perform(post("/auth/register").with(csrf()).contentType("application/x-www-form-urlencoded")
                .param("account","another_user").param("nickname","另一个人").param("password",OLD).param("confirmPassword",OLD))
                .andExpect(redirectedUrl("/login")).andReturn();
        String issued=(String)registered.getFlashMap().get("recoveryCode");
        mvc.perform(get("/login").flashAttrs(registered.getFlashMap())).andExpect(status().isOk())
                .andExpect(content().string(containsString(issued))).andExpect(header().string("Cache-Control",containsString("no-store")));
        mvc.perform(get("/login")).andExpect(content().string(not(containsString(issued))));
    }
    @Test void resetConsumesCodeAndUpdatesBcryptAndCredentialVersion() throws Exception {
        mvc.perform(reset(" RECOVERY_USER ",code)).andExpect(redirectedUrl("/login"));
        assertThat(jdbc.queryForObject("SELECT recovery_code_hash FROM users",String.class)).isNull();
        assertThat(jdbc.queryForObject("SELECT credential_version FROM users",Long.class)).isEqualTo(1);
        assertThat(passwords.matches(NEW,jdbc.queryForObject("SELECT password_hash FROM users",String.class))).isTrue();
        assertThatThrownBy(()->actor(OLD)).isInstanceOf(BusinessException.class);
        assertThat(actor(NEW).credentialVersion()).isEqualTo(1);
        mvc.perform(reset("recovery_user",code)).andExpect(status().isUnauthorized());
    }
    @Test void allPreviousSessionsAndServiceActorsAreRejected() throws Exception {
        var previous=actor(OLD); var first=session(previous); var second=session(previous);
        assertThat(recovery.reset(resetForm("recovery_user",code))).isTrue();
        mvc.perform(get("/api/session").session(first)).andExpect(status().isUnauthorized());
        mvc.perform(get("/user/profile").session(second)).andExpect(redirectedUrl("/login?required=true"));
        assertThatThrownBy(()->profiles.view(previous)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(()->recovery.issue(previous,issue(OLD))).isInstanceOf(BusinessException.class);
        mvc.perform(get("/api/session").session(session(actor(NEW)))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.credentialVersion").doesNotExist())
                .andExpect(jsonPath("$.data.recoveryCode").doesNotExist());
    }
    @Test void profileUpdatePreservesVersionAfterRecovery() throws Exception {
        recovery.reset(resetForm("recovery_user",code)); var session=session(actor(NEW));
        mvc.perform(post("/user/profile").session(session).with(csrf()).contentType("application/x-www-form-urlencoded").param("nickname","重置后的昵称"))
                .andExpect(redirectedUrl("/user/profile"));
        mvc.perform(get("/api/session").session(session)).andExpect(status().isOk()).andExpect(jsonPath("$.data.nickname").value("重置后的昵称"));
    }
    @Test void publicEntryAndSecurityPageEnforceAuthCsrfAndMethods() throws Exception {
        mvc.perform(get("/forgot-password")).andExpect(status().isOk()).andExpect(content().string(containsString("name=\"_csrf\"")));
        mvc.perform(get("/user/security")).andExpect(redirectedUrl("/login?required=true"));
        mvc.perform(post("/auth/reset-password").contentType("application/x-www-form-urlencoded")).andExpect(status().isForbidden());
        mvc.perform(post("/user/security/recovery-code").session(session(actor(OLD))).contentType("application/x-www-form-urlencoded").param("password",OLD))
                .andExpect(status().isForbidden());
        mvc.perform(get("/auth/reset-password")).andExpect(status().isMethodNotAllowed());
        mvc.perform(get("/user/security/recovery-code").session(session(actor(OLD)))).andExpect(status().isMethodNotAllowed());
    }
    @Test void issuingRequiresPasswordAndRotatesCodeWithoutChangingPasswordOrSessions() throws Exception {
        var user=actor(OLD);
        assertThat(recovery.issue(user,issue(NEW))).isEmpty();
        String next=recovery.issue(user,issue(OLD)).orElseThrow();
        assertThat(next).isNotEqualTo(code);
        assertThat(recovery.reset(resetForm("recovery_user",code))).isFalse();
        mvc.perform(get("/api/session").session(session(user))).andExpect(status().isOk());
        assertThat(recovery.reset(resetForm("recovery_user",next))).isTrue();
    }
    @Test void failureDoesNotRevealAccountExistenceAndSecretsAreNotReflected() throws Exception {
        String wrong="z".repeat(43);
        String known=mvc.perform(reset("recovery_user",wrong)).andExpect(status().isUnauthorized()).andReturn().getResponse().getContentAsString();
        String missing=mvc.perform(reset("unknown_user",wrong)).andExpect(status().isUnauthorized()).andReturn().getResponse().getContentAsString();
        for(String body:List.of(known,missing)) assertThat(body).contains("账号或恢复码无效").doesNotContain(wrong,NEW,code);
        assertThat(actor(OLD)).isNotNull();
    }
    @Test void expiredOrDisabledAccountsCannotResetOrBecomeEnabled() throws Exception {
        jdbc.update("UPDATE users SET recovery_code_expires_at=TIMESTAMP '2020-01-01 00:00:00'");
        mvc.perform(reset("recovery_user",code)).andExpect(status().isUnauthorized());
        jdbc.update("UPDATE users SET enabled=FALSE");
        mvc.perform(reset("recovery_user",code)).andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("SELECT enabled FROM users",Boolean.class)).isFalse();
        assertThat(jdbc.queryForObject("SELECT credential_version FROM users",Long.class)).isZero();
    }
    @Test void fiveFailuresPersistLockAndCorrectCodeWorksAfterTimeout() {
        for(int n=0;n<5;n++) assertThat(recovery.reset(resetForm("recovery_user","z".repeat(43)))).isFalse();
        assertThat(jdbc.queryForObject("SELECT recovery_failed_attempts FROM users",Integer.class)).isEqualTo(5);
        assertThat(jdbc.queryForObject("SELECT recovery_locked_until>CURRENT_TIMESTAMP FROM users",Boolean.class)).isTrue();
        assertThat(recovery.reset(resetForm("recovery_user",code))).isFalse();
        assertThat(recovery.issue(actor(OLD),issue(OLD))).isEmpty();
        jdbc.update("UPDATE users SET recovery_locked_until=TIMESTAMP '2020-01-01 00:00:00'");
        assertThat(recovery.reset(resetForm("recovery_user",code))).isTrue();
    }
    @Test void passwordsAndInjectedFieldsAreValidatedBeforeMutation() throws Exception {
        for(String field:List.of("id","userId","enabled","role","credentialVersion","recovery_code_hash"))
            mvc.perform(reset("recovery_user",code).param(field,"1")).andExpect(status().isBadRequest());
        for(String password:List.of("short","密".repeat(25),"nul\u0000password"))
            mvc.perform(post("/auth/reset-password").with(csrf()).contentType("application/x-www-form-urlencoded")
                    .param("account","recovery_user").param("recoveryCode",code).param("password",password).param("confirmPassword",password)).andExpect(status().isBadRequest());
        mvc.perform(post("/auth/reset-password").with(csrf()).contentType("application/x-www-form-urlencoded")
                .param("account","recovery_user").param("recoveryCode",code).param("password",NEW).param("confirmPassword","wrong-confirm")) .andExpect(status().isBadRequest());
        assertThat(actor(OLD)).isNotNull();
        assertThat(recovery.reset(resetForm("recovery_user",code))).isTrue();
    }
    @Test void simultaneousResetSucceedsExactlyOnce() throws Exception {
        var gate=new CountDownLatch(1);
        try(var executor=Executors.newFixedThreadPool(2)) {
            var attempts=new ArrayList<Future<Boolean>>();
            for(int n=0;n<2;n++) attempts.add(executor.submit(()->{gate.await();return recovery.reset(resetForm("recovery_user",code));}));
            gate.countDown(); var values=new ArrayList<Boolean>();
            for(var attempt:attempts) values.add(attempt.get(10,TimeUnit.SECONDS));
            assertThat(values).containsExactlyInAnyOrder(true,false);
        }
        assertThat(jdbc.queryForObject("SELECT credential_version FROM users",Long.class)).isEqualTo(1);
    }
    @Test void existingAccountsCanIssueAndHtmlNeverRepeatsPasswordOrStoredHash() throws Exception {
        jdbc.update("UPDATE users SET recovery_code_hash=NULL,recovery_code_expires_at=NULL");
        var session=session(actor(OLD));
        var result=mvc.perform(post("/user/security/recovery-code").session(session).with(csrf()).contentType("application/x-www-form-urlencoded").param("password",OLD))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andReturn();
        String issued=(String)result.getModelAndView().getModel().get("recoveryCode");
        assertThat(result.getResponse().getContentAsString()).contains(issued).doesNotContain(OLD);
        mvc.perform(get("/user/security").session(session)).andExpect(content().string(not(containsString(issued))));
        assertThat(recovery.reset(resetForm("recovery_user",issued))).isTrue();
    }
}
