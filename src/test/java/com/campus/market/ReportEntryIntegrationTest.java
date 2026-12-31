package com.campus.market;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import com.campus.market.common.auth.*;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.exception.BusinessException;
import com.campus.market.common.status.Role;
import com.campus.market.module.report.integration.ProductReportSubmission;
import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

/** Tests A's adapter using a test-only C contract double; not real report persistence. */
@SpringBootTest(properties="spring.datasource.url=jdbc:h2:mem:a6_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc @ActiveProfiles("preview") @Transactional
class ReportEntryIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean ProductReportSubmission submissions;
    static final SessionUser USER=new SessionUser(610001,"举报同学",Role.USER);

    @BeforeEach void fixtures() {
        jdbc.update("INSERT INTO users(id,account,password_hash,nickname,contact) VALUES(610001,'a6_reporter','unusable','举报同学','PRIVATE_CONTACT')");
        jdbc.update("INSERT INTO products(id,seller_id,title,category_id,area_id,price,description,audit_status) VALUES(610001,610001,'商品标题',1,1,10,'物品描述','APPROVED')");
    }
    MockHttpSession session() { var session=new MockHttpSession(); session.setAttribute(SessionKeys.CURRENT_USER,USER); return session; }

    @Test void entryRequiresLoginAndSubmissionsRequireCsrf() throws Exception {
        mvc.perform(get("/product/detail/610001")).andExpect(status().isOk())
                .andExpect(content().string(containsString("/product/610001/report")))
                .andExpect(content().string(containsString("登录后举报商品")));
        mvc.perform(get("/product/610001/report")).andExpect(redirectedUrl("/login?required=true"));
        mvc.perform(post("/product/610001/report").with(csrf()).contentType("application/x-www-form-urlencoded").param("reason","虚假描述"))
                .andExpect(redirectedUrl("/login?required=true"));
        mvc.perform(post("/product/610001/report").session(session()).contentType("application/x-www-form-urlencoded").param("reason","虚假描述"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(submissions);
    }
    @Test void realBeanEnablesEscapedFormWithCsrfAndNoPrivateData() throws Exception {
        jdbc.update("UPDATE products SET title=? WHERE id=610001","<script>bad()</script>");
        mvc.perform(get("/product/610001/report").session(session())).andExpect(status().isOk())
                .andExpect(content().string(containsString("name=\"_csrf\"")))
                .andExpect(content().string(containsString("name=\"reason\"")))
                .andExpect(content().string(containsString("&lt;script&gt;")))
                .andExpect(content().string(not(containsString("PRIVATE_CONTACT"))))
                .andExpect(content().string(not(containsString("<script>bad()"))));
        verifyNoInteractions(submissions);
    }
    @Test void successfulReceiptUsesSessionIdentityAndRedirectsWithPublicFeedback() throws Exception {
        when(submissions.submit(USER,610001,"虚假描述\n请核实","DANGEROUS")).thenReturn(new ProductReportSubmission.Receipt(42));
        mvc.perform(post("/product/610001/report").session(session()).with(csrf())
                .contentType("application/x-www-form-urlencoded").param("reason","  虚假描述\n请核实  "))
                .andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/product/list"))
                .andExpect(flash().attribute("successMessage",containsString("编号 42")));
        verify(submissions).submit(USER,610001,"虚假描述\n请核实","DANGEROUS");
    }
    @Test void invalidReasonOrInjectedIdentityNeverReachesBackend() throws Exception {
        for(String reason:new String[]{" ","x".repeat(301),"bad\u0000reason"}) {
            mvc.perform(post("/product/610001/report").session(session()).with(csrf())
                    .contentType("application/x-www-form-urlencoded").param("reason",reason)).andExpect(status().isBadRequest());
        }
        for(String field:new String[]{"id","productId","userId","reporterId","status","returnUrl"}) {
            mvc.perform(post("/product/610001/report").session(session()).with(csrf())
                    .contentType("application/x-www-form-urlencoded").param("reason","虚假描述").param(field,"1"))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(submissions);
    }
    @Test void duplicateKeepsReasonEscapedAndDoesNotClaimSuccess() throws Exception {
        String reason="<script>alert(1)</script>";
        when(submissions.submit(USER,610001,reason,"DANGEROUS")).thenThrow(new BusinessException(ErrorCode.STATE_CONFLICT));
        mvc.perform(post("/product/610001/report").session(session()).with(csrf())
                .contentType("application/x-www-form-urlencoded").param("reason",reason))
                .andExpect(status().isConflict()).andExpect(view().name("report/form"))
                .andExpect(content().string(containsString("已有待处理举报")))
                .andExpect(content().string(containsString("&lt;script&gt;")))
                .andExpect(flash().attributeCount(0));
    }
    @Test void hiddenOrMissingProductsCannotBeReportedEvenAfterOpeningForm() throws Exception {
        mvc.perform(get("/product/610001/report").session(session())).andExpect(status().isOk());
        for(String[] state:new String[][]{{"PENDING","ON_SALE"},{"REJECTED","ON_SALE"},{"BLOCKED","ON_SALE"},
                {"APPROVED","ORDERED"},{"APPROVED","SOLD"},{"APPROVED","OFF_SHELF"}}) {
            jdbc.update("UPDATE products SET audit_status=?,trade_status=? WHERE id=610001",state[0],state[1]);
            mvc.perform(get("/product/610001/report").session(session())).andExpect(status().isNotFound());
            mvc.perform(post("/product/610001/report").session(session()).with(csrf())
                    .contentType("application/x-www-form-urlencoded").param("reason","虚假描述")).andExpect(status().isNotFound());
        }
        mvc.perform(get("/product/99999999/report").session(session())).andExpect(status().isNotFound());
        verifyNoInteractions(submissions);
    }
    @Test void disabledUserIsBlockedAndExpiredAjaxSessionGetsStandardError() throws Exception {
        jdbc.update("UPDATE users SET enabled=FALSE WHERE id=610001");
        mvc.perform(get("/product/610001/report").session(session())).andExpect(redirectedUrl("/login?required=true"));
        mvc.perform(post("/product/610001/report").with(csrf()).header("X-Requested-With","XMLHttpRequest")
                .contentType("application/x-www-form-urlencoded").param("reason","虚假描述"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value(40100));
        verifyNoInteractions(submissions);
    }
    @Test void backendErrorsOrMissingReceiptNeverProduceSuccess() throws Exception {
        for(ErrorCode code:new ErrorCode[]{ErrorCode.NOT_FOUND,ErrorCode.DATABASE_UNAVAILABLE,ErrorCode.FORBIDDEN}) {
            doThrow(new BusinessException(code)).when(submissions).submit(USER,610001,"虚假描述","DANGEROUS");
            mvc.perform(post("/product/610001/report").session(session()).with(csrf())
                    .contentType("application/x-www-form-urlencoded").param("reason","虚假描述"))
                    .andExpect(status().is(code.status().value())).andExpect(flash().attributeCount(0));
        }
        doReturn(null).when(submissions).submit(USER,610001,"虚假描述","DANGEROUS");
        mvc.perform(post("/product/610001/report").session(session()).with(csrf())
                .contentType("application/x-www-form-urlencoded").param("reason","虚假描述"))
                .andExpect(status().isInternalServerError()).andExpect(flash().attributeCount(0));
        assertThatThrownBy(()->new ProductReportSubmission.Receipt(0)).isInstanceOf(IllegalArgumentException.class);
    }
}
