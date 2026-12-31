package com.campus.market;

import java.util.List;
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

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:received_review_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
    "market.preview-seed=false","market.product-images.cleanup-enabled=false"})
@AutoConfigureMockMvc @ActiveProfiles("preview") @Transactional
class ReceivedReviewWebIntegrationTest {
    static final SessionUser SELLER=new SessionUser(950001,"收评卖家",Role.USER),BUYER=new SessionUser(950002,"评价买家",Role.USER),
        OTHER=new SessionUser(950003,"另一卖家",Role.USER),ADMIN=new SessionUser(950004,"管理员",Role.ADMIN);
    static final String PAGE="/user/reviews/received",API="/api/user/reviews/received";
    @Autowired MockMvc mvc;@Autowired JdbcTemplate jdbc;@Autowired ReviewService reviews;@Autowired TradeStateService states;
    long nextProduct;
    record Fixture(long product,long order,long review) {}
    @BeforeEach void data() {
        jdbc.update("INSERT INTO users(id,account,password_hash,nickname,role,contact) VALUES(950001,'PRIVATE_SELLER_ACCOUNT','PRIVATE_HASH','收评卖家','USER','PRIVATE_SELLER_CONTACT'),(950002,'PRIVATE_BUYER_ACCOUNT','PRIVATE_HASH','评价买家','USER','PRIVATE_BUYER_CONTACT'),(950003,'PRIVATE_OTHER_ACCOUNT','PRIVATE_HASH','另一卖家','USER',NULL),(950004,'PRIVATE_ADMIN_ACCOUNT','PRIVATE_HASH','管理员','ADMIN',NULL)");
        jdbc.update("INSERT INTO meeting_areas(id,name) VALUES(950099,'评价验收区')");nextProduct=950010;
    }
    Fixture review(SessionUser seller,SessionUser buyer,String title,int score,String content) {
        long product=nextProduct++;
        jdbc.update("INSERT INTO products(id,seller_id,title,category_id,area_id,building_number,price,description,audit_status,trade_status) VALUES(?,?,?,1,950099,15,12.50,'合成测试','APPROVED','ON_SALE')",product,seller.id(),title);
        long order=states.createOrder(buyer,product).orderId();states.acceptOrder(seller,order);states.completeOrder(buyer,order);
        return new Fixture(product,order,reviews.create(buyer,order,score,content).reviewId());
    }
    Fixture review(String content) {return review(SELLER,BUYER,"交易教材",5,content);}
    MockHttpSession session(SessionUser actor) {var s=new MockHttpSession();s.setAttribute(SessionKeys.CURRENT_USER,actor);return s;}
    @Test void onlyAuthenticatedCurrentUserCanReadTheirReceivedReviews() throws Exception {
        review("SELLER_ONLY_REVIEW");
        mvc.perform(get(PAGE)).andExpect(redirectedUrl("/login?required=true"));
        mvc.perform(get(API)).andExpect(status().isUnauthorized());
        mvc.perform(get(API).session(session(SELLER))).andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(1));
        for(var actor:List.of(BUYER,OTHER,ADMIN)) mvc.perform(get(API).session(session(actor)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(0)).andExpect(content().string(not(containsString("SELLER_ONLY_REVIEW"))));
    }
    @Test void receivedQueryUsesOrderSellerAndCannotReadAnotherSellersReviews() throws Exception {
        var own=review(SELLER,BUYER,"本人售出",4,"OWN_RECEIVED");review(OTHER,BUYER,"他人售出",1,"OTHER_RECEIVED");
        mvc.perform(get(API).session(session(SELLER))).andExpect(jsonPath("$.data.total").value(1))
            .andExpect(jsonPath("$.data.items[0].orderId").value(own.order())).andExpect(jsonPath("$.data.items[0].content").value("OWN_RECEIVED"));
        mvc.perform(get(API).session(session(OTHER))).andExpect(jsonPath("$.data.total").value(1))
            .andExpect(jsonPath("$.data.items[0].content").value("OTHER_RECEIVED"));
    }
    @Test void userCanSwitchBetweenSentAndReceivedWithoutMixingTheRecords() throws Exception {
        review(OTHER,SELLER,"我买入的教材",3,"SENT_BY_ME");var received=review("RECEIVED_BY_ME");
        mvc.perform(get("/api/user/reviews").session(session(SELLER))).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.total").value(1)).andExpect(jsonPath("$.data.items[0].content").value("SENT_BY_ME"));
        mvc.perform(get(API).session(session(SELLER))).andExpect(jsonPath("$.data.total").value(1))
            .andExpect(jsonPath("$.data.items[0].content").value("RECEIVED_BY_ME"));
        mvc.perform(get("/user/reviews").session(session(SELLER))).andExpect(status().isOk())
            .andExpect(content().string(containsString("我发出的"))).andExpect(content().string(containsString("href=\""+PAGE+"\"")));
        mvc.perform(get(PAGE).session(session(SELLER))).andExpect(status().isOk()).andExpect(content().string(containsString("我收到的")))
            .andExpect(content().string(containsString("href=\"/user/reviews\"")))
            .andExpect(content().string(containsString("/order/"+received.order())))
            .andExpect(content().string(containsString("/seller/"+SELLER.id()+"/reviews")));
        mvc.perform(get("/order/"+received.order()).session(session(SELLER))).andExpect(status().isOk());
    }
    @Test void hiddenReviewsKeepARecordButNeverReturnTheirBodyOrAdministrationDetails() throws Exception {
        var fixture=review("HIDDEN_PRIVATE_BODY");reviews.hide(ADMIN,fixture.review(),"PRIVATE_MODERATION_REASON");
        mvc.perform(get(API).session(session(SELLER))).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
            .andExpect(jsonPath("$.data.total").value(1)).andExpect(jsonPath("$.data.items[0].hidden").value(true))
            .andExpect(jsonPath("$.data.items[0].content").isEmpty()).andExpect(jsonPath("$.data.items[0].hiddenBy").doesNotExist())
            .andExpect(content().string(not(containsString("HIDDEN_PRIVATE_BODY")))).andExpect(content().string(not(containsString("PRIVATE_MODERATION_REASON"))));
        mvc.perform(get(PAGE).session(session(SELLER))).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
            .andExpect(content().string(containsString("该评价已被管理员屏蔽"))).andExpect(content().string(not(containsString("HIDDEN_PRIVATE_BODY"))));
        assertThat(reviews.evidence(ADMIN,fixture.review()).content()).isEqualTo("HIDDEN_PRIVATE_BODY");
        assertThat(reviews.publicForSeller(SELLER.id(),1).total()).isZero();
    }
    @Test void deletedAndBlockedProductsKeepPrivateReviewHistoryWithoutChangingPublicRules() throws Exception {
        var deleted=review(SELLER,BUYER,"已删除商品",1,"DELETED_REVIEW");states.deleteProduct(SELLER,deleted.product());
        var blocked=review(SELLER,BUYER,"已屏蔽商品",4,"BLOCKED_REVIEW");states.forceOffShelf(ADMIN,blocked.product(),"管理处置");
        mvc.perform(get(API).session(session(SELLER))).andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(2))
            .andExpect(content().string(containsString("DELETED_REVIEW"))).andExpect(content().string(containsString("BLOCKED_REVIEW")));
        assertThat(reviews.publicForSeller(SELLER.id(),1).total()).isEqualTo(1);
        assertThat(reviews.publicOverview(SELLER.id()).orElseThrow().summary().averageScore()).isEqualByComparingTo("1.0");
        assertThat(jdbc.queryForObject("SELECT status FROM orders WHERE id=?",String.class,deleted.order())).isEqualTo("COMPLETED");
    }
    @Test void receivedPaginationIsStableAndKeepsItsRouteForEmptyOutOfRangePages() throws Exception {
        for(int i=0;i<13;i++) review("PAGED_"+String.format("%02d",i));
        jdbc.update("UPDATE reviews SET created_at='2026-01-01 12:00:00' WHERE author_id=?",BUYER.id());
        mvc.perform(get(API).session(session(SELLER))).andExpect(jsonPath("$.data.total").value(13))
            .andExpect(jsonPath("$.data.items.length()").value(12)).andExpect(jsonPath("$.data.items[0].content").value("PAGED_12"));
        mvc.perform(get(API).session(session(SELLER)).param("page","2"))
            .andExpect(jsonPath("$.data.items.length()").value(1)).andExpect(jsonPath("$.data.items[0].content").value("PAGED_00"));
        mvc.perform(get(PAGE).session(session(SELLER))).andExpect(content().string(containsString(PAGE+"?page=2")));
        mvc.perform(get(PAGE).session(session(SELLER)).param("page","3")).andExpect(status().isOk())
            .andExpect(content().string(containsString("返回第一页"))).andExpect(content().string(containsString(PAGE+"?page=1")));
    }
    @Test void receivedPageEscapesContentTitleAndAuthorAndDoesNotLeakAccountOrContact() throws Exception {
        review(SELLER,BUYER,"<script>TITLE_XSS</script>",5,"<script>REVIEW_XSS</script>");
        jdbc.update("UPDATE users SET nickname='<b>AUTHOR_XSS</b>' WHERE id=?",BUYER.id());
        mvc.perform(get(PAGE).session(session(SELLER))).andExpect(status().isOk())
            .andExpect(content().string(containsString("&lt;script&gt;TITLE_XSS&lt;/script&gt;")))
            .andExpect(content().string(containsString("&lt;script&gt;REVIEW_XSS&lt;/script&gt;")))
            .andExpect(content().string(containsString("&lt;b&gt;AUTHOR_XSS&lt;/b&gt;")))
            .andExpect(content().string(not(containsString("<script>TITLE_XSS"))))
            .andExpect(content().string(not(containsString("PRIVATE_"))));
        mvc.perform(get(API).session(session(SELLER))).andExpect(status().isOk()).andExpect(content().string(not(containsString("PRIVATE_"))))
            .andExpect(jsonPath("$.data.items[0].authorId").doesNotExist()).andExpect(jsonPath("$.data.items[0].sellerId").doesNotExist());
    }
    @Test void routesRejectIdentityInjectionDuplicateFieldsAndInvalidPages() throws Exception {
        for(String path:List.of(PAGE,API)) {
            for(String name:List.of("userId","sellerId","orderId","size","hidden"))
                mvc.perform(get(path).session(session(SELLER)).param(name,"1")).andExpect(status().isBadRequest());
            for(String page:List.of("0","-1","2147483648","word"))
                mvc.perform(get(path).session(session(SELLER)).param("page",page)).andExpect(status().isBadRequest());
            mvc.perform(get(path).session(session(SELLER)).param("page","1","2")).andExpect(status().isBadRequest());
        }
        mvc.perform(get(PAGE).session(session(SELLER))).andExpect(status().isOk()).andExpect(content().string(containsString("还没有收到评价")));
    }
    @Test void revokedCredentialsAndDisabledAccountsAreRejectedAtBothHttpAndServiceLayers() throws Exception {
        review("PRIVATE_RECEIVED_RECORD");
        jdbc.update("UPDATE users SET credential_version=credential_version+1 WHERE id=?",SELLER.id());
        mvc.perform(get(API).session(session(SELLER))).andExpect(status().isUnauthorized());
        assertThatThrownBy(()->reviews.received(SELLER,1)).isInstanceOf(BusinessException.class);
        jdbc.update("UPDATE users SET credential_version=0,enabled=FALSE WHERE id=?",SELLER.id());
        mvc.perform(get(PAGE).session(session(SELLER))).andExpect(redirectedUrl("/login?required=true"));
        assertThatThrownBy(()->reviews.received(SELLER,1)).isInstanceOf(BusinessException.class);
    }
    @Test void receivedReadsDoNotMutateReviewsAndOnlyCompletedBuyerReviewsQualify() throws Exception {
        var valid=review("VALID_REVIEW");var unfinished=review("UNFINISHED_REVIEW");var wrongAuthor=review("WRONG_AUTHOR");
        jdbc.update("UPDATE orders SET status='REJECTED' WHERE id=?",unfinished.order());
        jdbc.update("UPDATE reviews SET author_id=? WHERE id=?",OTHER.id(),wrongAuthor.review());
        long logs=jdbc.queryForObject("SELECT COUNT(*) FROM order_action_logs",Long.class);
        mvc.perform(get(API).session(session(SELLER))).andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(1))
            .andExpect(jsonPath("$.data.items[0].orderId").value(valid.order()));
        mvc.perform(get(PAGE).session(session(SELLER))).andExpect(status().isOk());
        mvc.perform(post(API).session(session(SELLER)).with(csrf())).andExpect(status().isMethodNotAllowed());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM order_action_logs",Long.class)).isEqualTo(logs);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM reviews",Long.class)).isEqualTo(3);
    }
}
