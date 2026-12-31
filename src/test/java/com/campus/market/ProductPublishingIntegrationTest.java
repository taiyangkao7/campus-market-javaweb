package com.campus.market;

import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import com.campus.market.common.auth.*;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.exception.BusinessException;
import com.campus.market.common.status.Role;
import com.campus.market.module.product.dto.ProductForm;
import com.campus.market.module.product.service.ProductService;
import java.math.BigDecimal;
import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:b2_publish_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1","market.preview-seed=false"})
@AutoConfigureMockMvc @ActiveProfiles("preview") @Transactional
class ProductPublishingIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ProductService products;
    static final SessionUser A=new SessionUser(820001,"发布同学",Role.USER);
    static final SessionUser B=new SessionUser(820002,"另一同学",Role.USER);

    @BeforeEach void users() {
        jdbc.update("INSERT INTO users(id,account,password_hash,nickname) VALUES(820001,'b2_one','TEST_ONLY','发布同学'),(820002,'b2_two','TEST_ONLY','另一同学')");
    }
    ProductForm form() {
        var f=new ProductForm(); f.setTitle("测试教材"); f.setCategoryId(1L);
        f.setAreaId(1L); f.setPrice(new BigDecimal("20.00")); f.setConditionText("九成新");
        f.setDescription("有少量笔记"); return f;
    }
    MockHttpSession session(SessionUser actor) {
        var s=new MockHttpSession(); s.setAttribute(SessionKeys.CURRENT_USER,actor); return s;
    }

    @Test void createHasRealPendingDataAndNoPublicVisibility() throws Exception {
        long id=products.create(A,form()).productId();
        assertThat(jdbc.queryForObject("SELECT seller_id FROM products WHERE id=?",Long.class,id)).isEqualTo(A.id());
        assertThat(jdbc.queryForObject("SELECT audit_status FROM products WHERE id=?",String.class,id)).isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("SELECT trade_status FROM products WHERE id=?",String.class,id)).isEqualTo("ON_SALE");
        assertThat(jdbc.queryForObject("SELECT current_order_id FROM products WHERE id=?",Long.class,id)).isNull();
        mvc.perform(get("/api/public/products/"+id)).andExpect(status().isNotFound());
        mvc.perform(get("/user/products").session(session(A))).andExpect(status().isOk()).andExpect(content().string(containsString("测试教材"))).andExpect(content().string(containsString("待审核")));
        mvc.perform(get("/api/user/products").session(session(B)).param("userId","820001")).andExpect(jsonPath("$.data.total").value(0));
    }

    @Test void htmlSubmitRedirectsAndFormHasCsrf() throws Exception {
        mvc.perform(get("/product/new").session(session(A))).andExpect(status().isOk()).andExpect(content().string(containsString("name=\"_csrf\"")));
        mvc.perform(post("/product/create").session(session(A)).with(csrf()).contentType("application/x-www-form-urlencoded")
            .param("title","真实发布教材").param("categoryId","1").param("areaId","1").param("building","1").param("price","15.50").param("conditionText","九成新").param("description","描述"))
            .andExpect(redirectedUrl("/user/products"));
        assertThat(products.mine(A,1).total()).isEqualTo(1);
    }

    @Test void loginCsrfAndInjectedOwnershipAreEnforced() throws Exception {
        mvc.perform(get("/product/new")).andExpect(redirectedUrl("/login?required=true"));
        mvc.perform(get("/user/products")).andExpect(redirectedUrl("/login?required=true"));
        mvc.perform(post("/api/products/create").session(session(A)).contentType("application/json").content("{}")).andExpect(status().isForbidden());
        mvc.perform(post("/product/create").session(session(A)).with(csrf()).contentType("application/x-www-form-urlencoded")
            .param("title","伪造身份").param("categoryId","1").param("areaId","1").param("building","1").param("price","10").param("conditionText","九成新").param("description","描述").param("sellerId","820002"))
            .andExpect(status().isBadRequest());
        mvc.perform(post("/api/products/create").session(session(A)).with(csrf()).contentType("application/json")
            .content("{\"title\":\"伪造审核\",\"categoryId\":1,\"areaId\":1,\"price\":10,\"conditionText\":\"九成新\",\"description\":\"描述\",\"auditStatus\":\"APPROVED\"}"))
            .andExpect(status().isBadRequest());
        assertThat(products.mine(A,1).total()).isZero();
    }

    @Test void invalidPriceAndDisabledDictionaryKeepFieldsAndRejectWrite() throws Exception {
        mvc.perform(post("/product/create").session(session(A)).with(csrf()).contentType("application/x-www-form-urlencoded")
            .param("title","保留的标题").param("categoryId","1").param("areaId","1").param("building","1").param("price","-1").param("conditionText","九成新").param("description","描述"))
            .andExpect(status().isBadRequest()).andExpect(view().name("product/form")).andExpect(content().string(containsString("保留的标题")));
        jdbc.update("UPDATE meeting_areas SET enabled=FALSE WHERE id=1");
        assertThatThrownBy(()->products.create(A,form())).isInstanceOfSatisfying(BusinessException.class,e->assertThat(e.error()).isEqualTo(ErrorCode.INVALID_ARGUMENT));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM products WHERE seller_id=820001",Long.class)).isZero();
    }

    @Test void disabledActorAndUnverifiedImagePathCannotWrite() {
        var image=form(); image.setImagePath("/uploads/another-user/photo.jpg");
        assertThatThrownBy(()->products.create(A,image)).isInstanceOfSatisfying(BusinessException.class,e->assertThat(e.error()).isEqualTo(ErrorCode.INVALID_ARGUMENT));
        jdbc.update("UPDATE users SET enabled=FALSE WHERE id=820001");
        assertThatThrownBy(()->products.create(A,form())).isInstanceOfSatisfying(BusinessException.class,e->assertThat(e.error()).isEqualTo(ErrorCode.LOGIN_REQUIRED));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM products WHERE seller_id=820001",Long.class)).isZero();
    }

    @Test void ownListingEscapesTitlesAndUsesStablePagination() throws Exception {
        for(int i=0;i<13;i++) products.create(A,form());
        var unsafe=form(); unsafe.setTitle("<script>alert(1)</script>"); products.create(B,unsafe);
        assertThat(products.mine(A,1).items()).hasSize(12);
        assertThat(products.mine(A,2).items()).hasSize(1);
        mvc.perform(get("/user/products").session(session(B))).andExpect(status().isOk())
            .andExpect(content().string(not(containsString("<script>alert(1)</script>"))))
            .andExpect(content().string(containsString("&lt;script&gt;")));
        mvc.perform(get("/api/user/products").session(session(A)).param("page","0")).andExpect(status().isBadRequest());
    }
}
