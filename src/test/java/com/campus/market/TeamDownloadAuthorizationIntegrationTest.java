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

import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties="app.team-downloads.enabled=true")
@AutoConfigureMockMvc
@ActiveProfiles("preview")
class TeamDownloadAuthorizationIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void users() {
        jdbc.update("DELETE FROM users");
        String[] accounts={"taiyangkao","ladao","yangguoshi","other_admin","normal_user"};
        for (int i=0;i<accounts.length;i++) {
            jdbc.update("INSERT INTO users(id,account,password_hash,nickname,role,enabled) VALUES(?,?,?,?,?,TRUE)",
                    i+1,accounts[i],"test-only","测试同学",i==4?"USER":"ADMIN");
        }
    }

    @Test
    void allThreeMembersHaveNavigationCenterEntryAndAuthorization() throws Exception {
        for (long id=1;id<=3;id++) {
            mvc.perform(get("/").session(session(id,Role.ADMIN))).andExpect(status().isOk())
                    .andExpect(content().string(containsString("team-download-nav")));
            mvc.perform(get("/user/center").session(session(id,Role.ADMIN))).andExpect(status().isOk())
                    .andExpect(content().string(containsString("team-download-entry")));
            mvc.perform(get("/internal/team-download-access").session(session(id,Role.ADMIN)))
                    .andExpect(status().isNoContent()).andExpect(header().string("Cache-Control","no-store"));
        }
    }

    @Test
    void anonymousVisitorsCannotSeeEntryAndAreSentToLogin() throws Exception {
        mvc.perform(get("/")).andExpect(status().isOk()).andExpect(content().string(not(containsString("/team-downloads/"))));
        mvc.perform(get("/internal/team-download-access")).andExpect(status().isFound()).andExpect(redirectedUrl("/login?required=true"));
    }

    @Test
    void otherAdminsAndNormalUsersCannotSeeEntryOrAuthorize() throws Exception {
        for (long id=4;id<=5;id++) {
            mvc.perform(get("/user/center").session(session(id,id==4?Role.ADMIN:Role.USER)))
                    .andExpect(status().isOk()).andExpect(content().string(not(containsString("/team-downloads/"))));
            mvc.perform(get("/internal/team-download-access").session(session(id,id==4?Role.ADMIN:Role.USER)))
                    .andExpect(status().isForbidden());
        }
    }

    @Test
    void NicknameParametersAndStaleAdminRolesCannotGrantAccess() throws Exception {
        jdbc.update("UPDATE users SET nickname='taiyangkao' WHERE id=5");
        mvc.perform(get("/internal/team-download-access?account=taiyangkao&role=ADMIN&userId=1")
                .session(session(5,Role.ADMIN))).andExpect(status().isForbidden());
        jdbc.update("UPDATE users SET role='USER' WHERE id=1");
        mvc.perform(get("/internal/team-download-access").session(session(1,Role.ADMIN))).andExpect(status().isForbidden());
    }

    @Test
    void DisabledAccountsAndExpiredCredentialsLoseAccessImmediately() throws Exception {
        jdbc.update("UPDATE users SET enabled=FALSE WHERE id=1");
        mvc.perform(get("/internal/team-download-access").session(session(1,Role.ADMIN)))
                .andExpect(status().isFound()).andExpect(redirectedUrl("/login?required=true"));
        jdbc.update("UPDATE users SET credential_version=1 WHERE id=2");
        mvc.perform(get("/internal/team-download-access").session(session(2,Role.ADMIN)))
                .andExpect(status().isFound()).andExpect(redirectedUrl("/login?required=true"));
    }

    private MockHttpSession session(long id,Role role) {
        var session=new MockHttpSession();
        session.setAttribute(SessionKeys.CURRENT_USER,new SessionUser(id,"测试同学",role));
        return session;
    }
}
