package com.campus.market;

import java.math.BigDecimal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.auth.SessionKeys;
import com.campus.market.common.auth.SessionUser;
import com.campus.market.common.exception.BusinessException;
import com.campus.market.common.status.Role;
import com.campus.market.module.product.dto.ProductForm;
import com.campus.market.module.product.service.ProductService;
import com.campus.market.module.trade.service.TradeStateService;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.hasEntry;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties="spring.datasource.url=jdbc:h2:mem:b2_local_integration;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc @ActiveProfiles("preview") @Transactional
class B2LocalIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ProductService products;
    @Autowired TradeStateService states;
    static final SessionUser SELLER = new SessionUser(960001,"seller",Role.USER,3);
    static final SessionUser BUYER = new SessionUser(960002,"buyer",Role.USER,4);

    @BeforeEach void seed() {
        jdbc.update("INSERT INTO users(id,account,password_hash,nickname,credential_version) VALUES(960001,'local_seller','TEST_ONLY','seller',3),(960002,'local_buyer','TEST_ONLY','buyer',4)");
    }
    MockHttpSession session(SessionUser actor) {
        var session = new MockHttpSession();
        session.setAttribute(SessionKeys.CURRENT_USER,actor);
        return session;
    }
    ProductForm form() {
        var form = new ProductForm();
        form.setTitle("local integration product");form.setCategoryId(1L);form.setAreaId(1L);
        form.setPrice(new BigDecimal("10.00"));form.setConditionText("good");form.setDescription("integration");
        return form;
    }
    @Test void personalCenterUsesRealProductAdapterAndProtectsItsParameters() throws Exception {
        products.create(SELLER,form());
        mvc.perform(get("/user/center").session(session(SELLER))).andExpect(status().isOk())
                .andExpect(model().attribute("memberAvailability",hasEntry("products",true)))
                .andExpect(model().attribute("memberAvailability",hasEntry("orders",true)));
        mvc.perform(get("/user/products").session(session(SELLER))).andExpect(status().isOk())
                .andExpect(view().name("product/mine"));
        mvc.perform(get("/user/products").param("userId","960002").session(session(SELLER)))
                .andExpect(status().isBadRequest());
    }
    @Test void recoveredAccountsKeepTheirCredentialVersionAcrossProductAndOrderServices() {
        long id = products.create(SELLER,form()).productId();
        jdbc.update("UPDATE products SET audit_status='APPROVED' WHERE id=?",id);
        assertThat(states.createOrder(BUYER,id).orderId()).isPositive();
        assertThatThrownBy(() -> products.create(new SessionUser(SELLER.id(),"seller",Role.USER,0),form()))
                .isInstanceOfSatisfying(BusinessException.class,e -> assertThat(e.error()).isEqualTo(ErrorCode.LOGIN_REQUIRED));
        jdbc.update("UPDATE users SET credential_version=5 WHERE id=960002");
        assertThatThrownBy(() -> states.createOrder(BUYER,id))
                .isInstanceOfSatisfying(BusinessException.class,e -> assertThat(e.error()).isEqualTo(ErrorCode.LOGIN_REQUIRED));
    }
}
