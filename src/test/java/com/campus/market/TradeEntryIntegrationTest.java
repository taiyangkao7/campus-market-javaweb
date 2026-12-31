package com.campus.market;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.auth.*;
import com.campus.market.common.exception.BusinessException;
import com.campus.market.common.page.PageRequest;
import com.campus.market.common.status.Role;
import com.campus.market.module.trade.integration.ProductPurchase;
import com.campus.market.module.user.dto.MemberSection;
import com.campus.market.module.user.integration.MemberActivityPage;
import com.campus.market.module.user.service.MemberActivityService;
import org.springframework.ui.ExtendedModelMap;
import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

/** A入口与适配器契约；生产ORDERS、REVIEWS均已有真实适配器。 */
@SpringBootTest(properties="spring.datasource.url=jdbc:h2:mem:a7_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc @ActiveProfiles("preview") @Transactional
class TradeEntryIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ActorAccess access;
    final FixturePage page=new FixturePage();
    @MockitoBean ProductPurchase purchases;
    static final SessionUser BUYER=new SessionUser(630001,"买家",Role.USER);
    static final SessionUser SELLER=new SessionUser(630002,"卖家",Role.USER);

    static class FixturePage implements MemberActivityPage {
        SessionUser actor; PageRequest paging; int calls; String view="test/member-orders";
        public MemberSection section() { return MemberSection.REVIEWS; }
        public String render(SessionUser actor,PageRequest paging,Model model) {
            this.actor=actor;this.paging=paging;calls++;
            model.addAttribute("sampleTitle","<script>PRIVATE_SAMPLE</script>");
            return view;
        }
    }
    @BeforeEach void fixtures() {
        jdbc.update("INSERT INTO users(id,account,password_hash,nickname,contact) VALUES(630001,'a7_buyer','unusable','买家','BUYER_PRIVATE'),(630002,'a7_seller','unusable','卖家','SELLER_PRIVATE')");
        jdbc.update("INSERT INTO products(id,seller_id,title,category_id,area_id,price,description,audit_status) VALUES(630001,630002,'整合测试商品',1,1,10,'测试物品','APPROVED')");
        page.calls=0;page.actor=null;page.paging=null;page.view="test/member-orders";
    }
    MockHttpSession session(SessionUser actor) {
        var session=new MockHttpSession();session.setAttribute(SessionKeys.CURRENT_USER,actor);return session;
    }
    @Test void availableBackendShowsBuyerFormAndOwnerCannotBuy() throws Exception {
        mvc.perform(get("/product/detail/630001")).andExpect(content().string(containsString("登录后申请购买")));
        mvc.perform(get("/product/detail/630001").session(session(BUYER)))
                .andExpect(content().string(containsString("action=\"/product/630001/purchase\"")))
                .andExpect(content().string(containsString("name=\"_csrf\"")))
                .andExpect(content().string(not(containsString("SELLER_PRIVATE"))));
        mvc.perform(get("/product/detail/630001").session(session(SELLER)))
                .andExpect(content().string(containsString("这是你发布的商品")))
                .andExpect(content().string(not(containsString("action=\"/product/630001/purchase\""))));
        mvc.perform(post("/product/630001/purchase").session(session(SELLER)).with(csrf()).contentType("application/x-www-form-urlencoded"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(purchases);
    }
    @Test void requiresLoginAndCsrfBeforeCallingTransaction() throws Exception {
        mvc.perform(post("/product/630001/purchase").with(csrf()).contentType("application/x-www-form-urlencoded"))
                .andExpect(redirectedUrl("/login?required=true"));
        mvc.perform(post("/product/630001/purchase").session(session(BUYER)).contentType("application/x-www-form-urlencoded"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(purchases);
    }
    @Test void contactReminderOnlyAppearsForTheSignedInActorWithMissingContact() throws Exception {
        mvc.perform(get("/product/new").session(session(BUYER)))
                .andExpect(content().string(not(containsString("data-contact-reminder"))));
        mvc.perform(get("/product/detail/630001").session(session(BUYER)))
                .andExpect(content().string(not(containsString("data-contact-reminder"))));
        jdbc.update("UPDATE users SET contact='   ' WHERE id=?",BUYER.id());
        mvc.perform(get("/product/new").session(session(BUYER)))
                .andExpect(content().string(containsString("data-form-id=\"product-save-form\"")));
        mvc.perform(get("/product/detail/630001").session(session(BUYER)))
                .andExpect(content().string(containsString("data-form-id=\"product-purchase-form\"")))
                .andExpect(content().string(not(containsString("SELLER_PRIVATE"))));
        mvc.perform(get("/product/detail/630001"))
                .andExpect(content().string(not(containsString("data-contact-reminder"))));
    }
    @Test void successfulReceiptUsesVerifiedActorAndFixedRedirect() throws Exception {
        when(purchases.create(BUYER,630001)).thenReturn(new ProductPurchase.Receipt(900001));
        mvc.perform(post("/product/630001/purchase").session(session(BUYER)).with(csrf()).contentType("application/x-www-form-urlencoded"))
                .andExpect(redirectedUrl("/user/orders"))
                .andExpect(flash().attribute("successMessage",containsString("900001")));
        verify(purchases).create(BUYER,630001);
    }
    @Test void clientIdentityPriceAndReturnUrlAreRejected() throws Exception {
        for(String field:new String[]{"id","productId","userId","buyerId","sellerId","price","returnUrl"}) {
            mvc.perform(post("/product/630001/purchase").session(session(BUYER)).with(csrf())
                    .contentType("application/x-www-form-urlencoded").param(field,"1"))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(purchases);
    }
    @Test void staleOrDisabledSessionNeverReachesBackend() throws Exception {
        jdbc.update("UPDATE users SET credential_version=1 WHERE id=630001");
        mvc.perform(post("/product/630001/purchase").session(session(BUYER)).with(csrf())
                .contentType("application/x-www-form-urlencoded").accept("application/json"))
                .andExpect(status().isUnauthorized());
        jdbc.update("UPDATE users SET enabled=FALSE WHERE id=630002");
        mvc.perform(get("/user/orders").session(session(SELLER))).andExpect(redirectedUrl("/login?required=true"));
        verifyNoInteractions(purchases);assertThat(page.calls).isZero();
    }
    @Test void changedVisibilityIsRecheckedOnPost() throws Exception {
        mvc.perform(get("/product/detail/630001").session(session(BUYER))).andExpect(status().isOk());
        jdbc.update("UPDATE products SET trade_status='ORDERED' WHERE id=630001");
        mvc.perform(post("/product/630001/purchase").session(session(BUYER)).with(csrf()).contentType("application/x-www-form-urlencoded"))
                .andExpect(status().isNotFound());
        verifyNoInteractions(purchases);
    }
    @Test void conflictAndBackendFailureNeverClaimSuccess() throws Exception {
        when(purchases.create(BUYER,630001)).thenThrow(new BusinessException(ErrorCode.STATE_CONFLICT));
        mvc.perform(post("/product/630001/purchase").session(session(BUYER)).with(csrf()).contentType("application/x-www-form-urlencoded"))
                .andExpect(status().isConflict()).andExpect(flash().attributeCount(0));
        doThrow(new IllegalStateException("PRIVATE_INTERNAL")).when(purchases).create(BUYER,630001);
        mvc.perform(post("/product/630001/purchase").session(session(BUYER)).with(csrf()).contentType("application/x-www-form-urlencoded"))
                .andExpect(status().isInternalServerError()).andExpect(content().string(not(containsString("PRIVATE_INTERNAL"))))
                .andExpect(flash().attributeCount(0));
    }
    @Test void invalidReceiptIsFailure() throws Exception {
        when(purchases.create(BUYER,630001)).thenReturn(new ProductPurchase.Receipt(0));
        mvc.perform(post("/product/630001/purchase").session(session(BUYER)).with(csrf()).contentType("application/x-www-form-urlencoded"))
                .andExpect(status().isInternalServerError()).andExpect(flash().attributeCount(0));
    }
    @Test void memberAdapterGetsOnlyActorAndFixedPageSize() throws Exception {
        var model=new ExtendedModelMap();
        var adapters=new MemberActivityService(java.util.List.of(page),access);
        assertThat(adapters.render(MemberSection.REVIEWS,BUYER,PageRequest.of(2,null),model)).isEqualTo("test/member-orders");
        assertThat(model.getAttribute("currentUser")).isEqualTo(BUYER);
        assertThat(page.actor).isEqualTo(BUYER);assertThat(page.paging).isEqualTo(PageRequest.of(2,null));
        mvc.perform(get("/user/center").session(session(BUYER))).andExpect(status().isOk())
                .andExpect(model().attribute("memberAvailability",hasEntry("orders",true)))
                .andExpect(model().attribute("memberAvailability",hasEntry("products",true)));
    }
    @Test void memberPageRejectsIdentityAndInvalidPagination() throws Exception {
        mvc.perform(get("/user/reviews")).andExpect(redirectedUrl("/login?required=true"));
        for(String parameter:new String[]{"userId","buyerId","size","returnUrl"}) {
            mvc.perform(get("/user/reviews").param(parameter,"2").session(session(BUYER))).andExpect(status().isBadRequest());
        }
        mvc.perform(get("/user/reviews").param("page","0").session(session(BUYER))).andExpect(status().isBadRequest());
        assertThat(page.calls).isZero();
    }
    @Test void adapterCannotRedirectToArbitraryUrl() throws Exception {
        page.view="redirect:https://example.invalid";
        var adapters=new MemberActivityService(java.util.List.of(page),access);
        assertThatThrownBy(()->adapters.render(MemberSection.REVIEWS,BUYER,PageRequest.of(1,null),new ExtendedModelMap()))
            .isInstanceOf(IllegalStateException.class);
    }
}
