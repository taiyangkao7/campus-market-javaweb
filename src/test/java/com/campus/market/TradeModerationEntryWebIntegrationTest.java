package com.campus.market;

import java.util.*;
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
import com.campus.market.common.exception.BusinessException;
import com.campus.market.common.status.Role;
import com.campus.market.module.trade.service.*;
import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:trade_moderation_entries;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
    "market.preview-seed=false","market.product-images.cleanup-enabled=false"})
@AutoConfigureMockMvc @ActiveProfiles("preview") @Transactional
class TradeModerationEntryWebIntegrationTest {
    static final SessionUser SELLER=new SessionUser(970001,"处置卖家",Role.USER),BUYER=new SessionUser(970002,"处置买家",Role.USER),
        ADMIN=new SessionUser(970003,"处置管理员",Role.ADMIN);
    static final String PAGE="/admin/trade/products",API="/api/admin/trade/products";
    @Autowired MockMvc mvc;@Autowired JdbcTemplate jdbc;@Autowired TradeStateService states;
    @Autowired TradeModerationQueryService queries;
    long nextProduct,initial;
    @BeforeEach void data() {
        jdbc.update("INSERT INTO users(id,account,password_hash,nickname,role,contact) VALUES(970001,'PRIVATE_SELLER_ACCOUNT','PRIVATE_HASH','处置卖家','USER','PRIVATE_SELLER_CONTACT'),(970002,'PRIVATE_BUYER_ACCOUNT','PRIVATE_HASH','处置买家','USER','PRIVATE_BUYER_CONTACT'),(970003,'PRIVATE_ADMIN_ACCOUNT','PRIVATE_HASH','处置管理员','ADMIN',NULL)");
        jdbc.update("INSERT INTO meeting_areas(id,name) VALUES(970099,'处置测试区')");
        nextProduct=970010;initial=product("默认教材");
    }
    long product(String title) {
        long id=nextProduct++;
        jdbc.update("INSERT INTO products(id,seller_id,title,category_id,area_id,building_number,price,description,audit_status,trade_status) VALUES(?,970001,?,1,970099,15,12.50,'合成测试','APPROVED','ON_SALE')",id,title);
        return id;
    }
    long waiting(long product) {long order=states.createOrder(BUYER,product).orderId();states.acceptOrder(SELLER,order);return order;}
    MockHttpSession session(SessionUser actor) {var s=new MockHttpSession();s.setAttribute(SessionKeys.CURRENT_USER,actor);return s;}
    String route(long product) {return PAGE+"/"+product;}
    @Test void onlyCurrentAdministratorsCanReadOrSeeTheCenterEntry() throws Exception {
        mvc.perform(get(PAGE)).andExpect(redirectedUrl("/login?required=true"));
        mvc.perform(get(API)).andExpect(status().isUnauthorized());
        for(var actor:List.of(SELLER,BUYER)) {
            mvc.perform(get(PAGE).session(session(actor))).andExpect(status().isForbidden());
            mvc.perform(get(API).session(session(actor))).andExpect(status().isForbidden());
        }
        mvc.perform(get("/user/center").session(session(ADMIN))).andExpect(content().string(containsString("href=\""+PAGE+"\"")));
        mvc.perform(get("/user/center").session(session(BUYER))).andExpect(content().string(not(containsString("href=\""+PAGE+"\""))));
        mvc.perform(get(PAGE).session(session(ADMIN))).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"));
        mvc.perform(get(API).session(session(ADMIN))).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"));
    }
    @Test void serviceChecksDatabaseRoleEnabledStateAndCredentialVersion() throws Exception {
        assertThatThrownBy(()->queries.products(BUYER,"all","all",null,null,1)).isInstanceOf(BusinessException.class);
        jdbc.update("UPDATE users SET role='USER' WHERE id=?",ADMIN.id());
        mvc.perform(get(API).session(session(ADMIN))).andExpect(status().isForbidden());
        assertThatThrownBy(()->queries.products(ADMIN,"all","all",null,null,1)).isInstanceOf(BusinessException.class);
        jdbc.update("UPDATE users SET role='ADMIN',credential_version=credential_version+1 WHERE id=?",ADMIN.id());
        mvc.perform(get(API).session(session(ADMIN))).andExpect(status().isUnauthorized());
        assertThatThrownBy(()->queries.products(ADMIN,"all","all",null,null,1)).isInstanceOf(BusinessException.class);
        jdbc.update("UPDATE users SET credential_version=0,enabled=FALSE WHERE id=?",ADMIN.id());
        mvc.perform(get(API).session(session(ADMIN))).andExpect(status().isUnauthorized());
        assertThatThrownBy(()->queries.products(ADMIN,"all","all",null,null,1)).isInstanceOf(BusinessException.class);
    }
    @Test void filtersComposeAcrossTradeAuditProductAndTitleAndOmitDeletedProducts() throws Exception {
        long ordered=product("目标教材"),order=waiting(ordered),pending=product("待审教材"),deleted=product("已删除教材");
        jdbc.update("UPDATE products SET audit_status='PENDING' WHERE id=?",pending);
        jdbc.update("UPDATE products SET deleted_at=CURRENT_TIMESTAMP WHERE id=?",deleted);
        mvc.perform(get(API).session(session(ADMIN))).andExpect(jsonPath("$.data.total").value(3));
        mvc.perform(get(API).session(session(ADMIN)).param("tradeStatus","ORDERED").param("auditStatus","APPROVED")
                .param("productId",Long.toString(ordered)).param("keyword","  目标  "))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(1))
            .andExpect(jsonPath("$.data.items[0].productId").value(ordered)).andExpect(jsonPath("$.data.items[0].currentOrderId").value(order))
            .andExpect(jsonPath("$.data.items[0].currentOrderStatus").value("WAITING_HANDOVER"));
        mvc.perform(get(API).session(session(ADMIN)).param("auditStatus","PENDING"))
            .andExpect(jsonPath("$.data.total").value(1)).andExpect(jsonPath("$.data.items[0].productId").value(pending));
        mvc.perform(get(API).session(session(ADMIN)).param("productId",Long.toString(deleted))).andExpect(jsonPath("$.data.total").value(0));
    }
    @Test void keywordSearchTreatsSqlWildcardsAndInjectionTextAsLiteralInput() throws Exception {
        long match=product("优惠50%_!教材");product("优惠50xx教材");
        mvc.perform(get(API).session(session(ADMIN)).param("keyword","50%_!"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(1)).andExpect(jsonPath("$.data.items[0].productId").value(match));
        mvc.perform(get(API).session(session(ADMIN)).param("keyword","' OR 1=1 --"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(0));
    }
    @Test void twelveItemPaginationUsesIdForTiesAndPreservesEncodedFilters() throws Exception {
        for(int i=0;i<13;i++) product("分页&教材 "+String.format("%02d",i));
        jdbc.update("UPDATE products SET updated_at='2026-01-01 12:00:00' WHERE seller_id=?",SELLER.id());
        mvc.perform(get(API).session(session(ADMIN)).param("keyword","分页&教材"))
            .andExpect(jsonPath("$.data.total").value(13)).andExpect(jsonPath("$.data.items.length()").value(12))
            .andExpect(jsonPath("$.data.items[0].title").value("分页&教材 12"));
        mvc.perform(get(API).session(session(ADMIN)).param("keyword","分页&教材").param("page","2"))
            .andExpect(jsonPath("$.data.items.length()").value(1)).andExpect(jsonPath("$.data.items[0].title").value("分页&教材 00"));
        mvc.perform(get(PAGE).session(session(ADMIN)).param("keyword","分页&教材").param("tradeStatus","ON_SALE").param("auditStatus","APPROVED"))
            .andExpect(status().isOk()).andExpect(content().string(containsString("page=2")))
            .andExpect(content().string(containsString("tradeStatus=ON_SALE"))).andExpect(content().string(containsString("auditStatus=APPROVED")))
            .andExpect(content().string(containsString("%26")));
    }
    @Test void listEscapesTitlesAndNicknamesAndNeverReturnsAccountsPasswordsOrContacts() throws Exception {
        long product=product("<script>PRODUCT_XSS</script>");
        jdbc.update("UPDATE users SET nickname='<b>SELLER_XSS</b>' WHERE id=?",SELLER.id());
        mvc.perform(get(PAGE).session(session(ADMIN))).andExpect(status().isOk())
            .andExpect(content().string(containsString("&lt;script&gt;PRODUCT_XSS&lt;/script&gt;")))
            .andExpect(content().string(containsString("&lt;b&gt;SELLER_XSS&lt;/b&gt;")))
            .andExpect(content().string(not(containsString("<script>PRODUCT_XSS"))))
            .andExpect(content().string(not(containsString("PRIVATE_"))));
        mvc.perform(get(API).session(session(ADMIN)).param("productId",Long.toString(product)))
            .andExpect(status().isOk()).andExpect(content().string(not(containsString("PRIVATE_"))))
            .andExpect(jsonPath("$.data.items[0].sellerId").doesNotExist()).andExpect(jsonPath("$.data.items[0].contact").doesNotExist());
    }
    @Test void listRoutesRejectInvalidUnknownAndDuplicateParameters() throws Exception {
        for(String path:List.of(PAGE,API)) {
            for(String state:List.of("INVALID","all' OR 1=1","ordered"))
                mvc.perform(get(path).session(session(ADMIN)).param("tradeStatus",state)).andExpect(status().isBadRequest());
            mvc.perform(get(path).session(session(ADMIN)).param("auditStatus","invalid")).andExpect(status().isBadRequest());
            for(String id:List.of("0","-1","1.5","9223372036854775808"))
                mvc.perform(get(path).session(session(ADMIN)).param("productId",id)).andExpect(status().isBadRequest());
            for(String page:List.of("0","-1","2147483648","word"))
                mvc.perform(get(path).session(session(ADMIN)).param("page",page)).andExpect(status().isBadRequest());
            mvc.perform(get(path).session(session(ADMIN)).param("page","1","2")).andExpect(status().isBadRequest());
            mvc.perform(get(path).session(session(ADMIN)).param("keyword","a","b")).andExpect(status().isBadRequest());
            mvc.perform(get(path).session(session(ADMIN)).param("sellerId","1")).andExpect(status().isBadRequest());
            mvc.perform(get(path).session(session(ADMIN)).param("keyword","x".repeat(101))).andExpect(status().isBadRequest());
            mvc.perform(get(path).session(session(ADMIN)).param("keyword","\n教材")).andExpect(status().isBadRequest());
        }
    }
    @Test void emptyAndOutOfRangePagesOfferAnExplicitResultAndFirstPageLink() throws Exception {
        mvc.perform(get(PAGE).session(session(ADMIN)).param("productId","99999999"))
            .andExpect(status().isOk()).andExpect(content().string(containsString("没有符合条件的商品")));
        mvc.perform(get(PAGE).session(session(ADMIN)).param("page","2"))
            .andExpect(status().isOk()).andExpect(content().string(containsString("返回第一页")));
        mvc.perform(get(PAGE+"/99999999").session(session(ADMIN))).andExpect(status().isNotFound());
    }
    @Test void getRequestsOnlyReadAndLinkToTheExistingModerationPage() throws Exception {
        long order=waiting(initial);var before=jdbc.queryForMap("SELECT audit_status,trade_status,current_order_id,updated_at FROM products WHERE id=?",initial);
        long logCount=jdbc.queryForObject("SELECT COUNT(*) FROM trade_moderation_logs",Long.class);
        mvc.perform(get(PAGE).session(session(ADMIN))).andExpect(status().isOk())
            .andExpect(content().string(containsString("href=\""+route(initial)+"\"")));
        mvc.perform(get(route(initial)).session(session(ADMIN))).andExpect(status().isOk())
            .andExpect(content().string(containsString("返回交易处置列表"))).andExpect(content().string(containsString("暂无管理处置记录")));
        assertThat(jdbc.queryForMap("SELECT audit_status,trade_status,current_order_id,updated_at FROM products WHERE id=?",initial)).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM trade_moderation_logs",Long.class)).isEqualTo(logCount);
        assertThat(jdbc.queryForObject("SELECT status FROM orders WHERE id=?",String.class,order)).isEqualTo("WAITING_HANDOVER");
    }
    @Test void disabledSellerAndLockedOrderCanBeLocatedAndClosedThroughTheExistingForm() throws Exception {
        long order=waiting(initial),change=states.requestCancellation(BUYER,order,"CANCELLATION","取消申请").requestId();
        jdbc.update("UPDATE users SET enabled=FALSE WHERE id=?",SELLER.id());
        mvc.perform(get(PAGE).session(session(ADMIN)).param("tradeStatus","ORDERED"))
            .andExpect(status().isOk()).andExpect(content().string(containsString("账号已停用")))
            .andExpect(content().string(containsString("待交接")));
        mvc.perform(post(route(initial)+"/force-off-shelf").session(session(ADMIN)).contentType("application/x-www-form-urlencoded").param("reason","停用账户订单处置"))
            .andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT status FROM orders WHERE id=?",String.class,order)).isEqualTo("WAITING_HANDOVER");
        mvc.perform(post(route(initial)+"/force-off-shelf").session(session(ADMIN)).with(csrf()).contentType("application/x-www-form-urlencoded").param("reason","停用账户订单处置"))
            .andExpect(redirectedUrl(route(initial)));
        assertThat(jdbc.queryForObject("SELECT status FROM orders WHERE id=?",String.class,order)).isEqualTo("ADMIN_CLOSED");
        assertThat(jdbc.queryForObject("SELECT status FROM order_change_requests WHERE id=?",String.class,change)).isEqualTo("VOIDED");
        assertThat(jdbc.queryForObject("SELECT current_order_id FROM products WHERE id=?",Long.class,initial)).isNull();
        mvc.perform(get(API).session(session(ADMIN)).param("tradeStatus","OFF_SHELF").param("auditStatus","BLOCKED"))
            .andExpect(jsonPath("$.data.total").value(1)).andExpect(jsonPath("$.data.items[0].currentOrderId").isEmpty());
        mvc.perform(get(route(initial)).session(session(ADMIN))).andExpect(content().string(containsString("停用账户订单处置")));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM trade_moderation_logs WHERE product_id=? AND action='FORCE_OFF_SHELF'",Long.class,initial)).isEqualTo(1);
    }
    @Test void moderatingASoldProductKeepsCompletedOrderAndSaleTimeAndIsIdempotent() throws Exception {
        long order=waiting(initial);states.completeOrder(BUYER,order);
        var soldAt=jdbc.queryForObject("SELECT sold_at FROM products WHERE id=?",java.sql.Timestamp.class,initial);
        for(int attempt=0;attempt<2;attempt++) mvc.perform(post(route(initial)+"/force-off-shelf").session(session(ADMIN)).with(csrf())
            .contentType("application/x-www-form-urlencoded").param("reason","成交后违规处置")).andExpect(redirectedUrl(route(initial)));
        mvc.perform(get(API).session(session(ADMIN)).param("tradeStatus","SOLD").param("auditStatus","BLOCKED"))
            .andExpect(jsonPath("$.data.total").value(1)).andExpect(jsonPath("$.data.items[0].productId").value(initial));
        assertThat(jdbc.queryForObject("SELECT status FROM orders WHERE id=?",String.class,order)).isEqualTo("COMPLETED");
        assertThat(jdbc.queryForObject("SELECT sold_at FROM products WHERE id=?",java.sql.Timestamp.class,initial)).isEqualTo(soldAt);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM trade_moderation_logs WHERE product_id=? AND action='FORCE_OFF_SHELF'",Long.class,initial)).isEqualTo(1);
    }
    @Test void invalidReasonCannotChangeTheProductOrItsOrder() throws Exception {
        long order=waiting(initial);
        mvc.perform(post(route(initial)+"/force-off-shelf").session(session(ADMIN)).with(csrf()).contentType("application/x-www-form-urlencoded").param("reason"," "))
            .andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT status FROM orders WHERE id=?",String.class,order)).isEqualTo("WAITING_HANDOVER");
        assertThat(jdbc.queryForObject("SELECT audit_status FROM products WHERE id=?",String.class,initial)).isEqualTo("APPROVED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM trade_moderation_logs WHERE product_id=?",Long.class,initial)).isZero();
    }
}
