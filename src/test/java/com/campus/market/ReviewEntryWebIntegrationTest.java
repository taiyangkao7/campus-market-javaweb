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
import com.campus.market.common.status.Role;
import com.campus.market.module.trade.service.*;
import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:review_entries;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
    "market.preview-seed=false","market.product-images.cleanup-enabled=false"})
@AutoConfigureMockMvc @ActiveProfiles("preview") @Transactional
class ReviewEntryWebIntegrationTest {
    static final SessionUser SELLER=new SessionUser(980001,"评价卖家",Role.USER),BUYER=new SessionUser(980002,"评价买家",Role.USER),
        OTHER=new SessionUser(980003,"其他用户",Role.USER),ADMIN=new SessionUser(980004,"评价管理员",Role.ADMIN);
    @Autowired MockMvc mvc;@Autowired JdbcTemplate jdbc;@Autowired ReviewService reviews;@Autowired TradeStateService states;
    long nextProduct;
    record Fixture(long product,long order,long review) {}
    @BeforeEach void data() {
        jdbc.update("INSERT INTO users(id,account,password_hash,nickname,role,contact) VALUES(980001,'PRIVATE_ACCOUNT_SELLER','PRIVATE_HASH','评价卖家','USER','PRIVATE_CONTACT_SELLER'),(980002,'PRIVATE_ACCOUNT_BUYER','PRIVATE_HASH','评价买家','USER','PRIVATE_CONTACT_BUYER'),(980003,'PRIVATE_ACCOUNT_OTHER','PRIVATE_HASH','其他用户','USER',NULL),(980004,'PRIVATE_ACCOUNT_ADMIN','PRIVATE_HASH','评价管理员','ADMIN',NULL)");
        jdbc.update("INSERT INTO meeting_areas(id,name) VALUES(980099,'评价测试区')");nextProduct=980010;product("当前在售教材");
    }
    long product(String title) {
        long id=nextProduct++;
        jdbc.update("INSERT INTO products(id,seller_id,title,category_id,area_id,building_number,price,description,audit_status,trade_status) VALUES(?,980001,?,1,980099,15,10,'合成测试','APPROVED','ON_SALE')",id,title);
        return id;
    }
    Fixture review(int score,String content) {
        long p=product("交易教材"),o=states.createOrder(BUYER,p).orderId();states.acceptOrder(SELLER,o);states.completeOrder(BUYER,o);
        return new Fixture(p,o,reviews.create(BUYER,o,score,content).reviewId());
    }
    MockHttpSession session(SessionUser actor) {var s=new MockHttpSession();s.setAttribute(SessionKeys.CURRENT_USER,actor);return s;}
    String sellerPath() {return "/seller/"+SELLER.id()+"/reviews";}
    String publicApi() {return "/api/public/sellers/"+SELLER.id()+"/reviews";}
    @Test void productDetailsLinkToPublicReviewsAndShowTheirFilteredAverage() throws Exception {
        review(5,"公开评价甲");review(3,"公开评价乙");var hidden=review(1,"HIDDEN_BODY");reviews.hide(ADMIN,hidden.review(),"不公开");
        mvc.perform(get("/product/detail/980010")).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
            .andExpect(content().string(containsString(sellerPath()))).andExpect(content().string(containsString("4.0")))
            .andExpect(content().string(not(containsString("HIDDEN_BODY"))));
        var summary=reviews.publicOverview(SELLER.id()).orElseThrow().summary();assertThat(summary.count()).isEqualTo(2);
        assertThat(summary.averageScore()).isEqualByComparingTo("4.0");
        mvc.perform(get("/api/public/products/980010")).andExpect(status().isOk()).andExpect(jsonPath("$.data.sellerId").doesNotExist());
    }
    @Test void publicPageAndApiEscapeTextAndNeverExposePrivateOrderOrAccountData() throws Exception {
        var f=review(5,"<script>PUBLIC_REVIEW</script>");jdbc.update("UPDATE users SET nickname=? WHERE id=?","<b>买家</b>",BUYER.id());
        mvc.perform(get(sellerPath())).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
            .andExpect(content().string(containsString("&lt;script&gt;PUBLIC_REVIEW&lt;/script&gt;")))
            .andExpect(content().string(containsString("&lt;b&gt;买家&lt;/b&gt;")))
            .andExpect(content().string(not(containsString("<script>PUBLIC_REVIEW"))))
            .andExpect(content().string(not(containsString("PRIVATE_"))))
            .andExpect(content().string(not(containsString("/order/"+f.order()))));
        mvc.perform(get(publicApi())).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
            .andExpect(jsonPath("$.data.items[0].orderId").doesNotExist()).andExpect(jsonPath("$.data.items[0].reviewId").doesNotExist())
            .andExpect(content().string(not(containsString("PRIVATE_"))));
    }
    @Test void publicListAndSummaryKeepDeletedProductsButExcludeHiddenBlockedAndUnfinishedTransactions() throws Exception {
        review(5,"VISIBLE_ONLY");var hidden=review(1,"HIDDEN_ONLY");reviews.hide(ADMIN,hidden.review(),"屏蔽");
        var deleted=review(1,"DELETED_PRODUCT_REVIEW");jdbc.update("UPDATE products SET deleted_at=CURRENT_TIMESTAMP WHERE id=?",deleted.product());
        var blocked=review(1,"BLOCKED_ONLY");states.forceOffShelf(ADMIN,blocked.product(),"屏蔽商品");
        var unfinished=review(1,"UNFINISHED_ONLY");jdbc.update("UPDATE orders SET status='REJECTED' WHERE id=?",unfinished.order());
        mvc.perform(get(sellerPath())).andExpect(status().isOk()).andExpect(content().string(containsString("VISIBLE_ONLY")))
            .andExpect(content().string(not(containsString("HIDDEN_ONLY")))).andExpect(content().string(containsString("DELETED_PRODUCT_REVIEW")))
            .andExpect(content().string(not(containsString("BLOCKED_ONLY")))).andExpect(content().string(not(containsString("UNFINISHED_ONLY"))));
        var summary=reviews.publicOverview(SELLER.id()).orElseThrow().summary();assertThat(summary.count()).isEqualTo(2);assertThat(summary.averageScore()).isEqualByComparingTo("3.0");
    }
    @Test void sellerDeletingACompletedOneStarProductCannotRemoveItsReviewOrImproveTheirAverage() throws Exception {
        review(5,"FIVE_STAR_REVIEW");var low=review(1,"ONE_STAR_REVIEW_MUST_REMAIN");
        assertThat(reviews.publicOverview(SELLER.id()).orElseThrow().summary().averageScore()).isEqualByComparingTo("3.0");
        mvc.perform(post("/product/"+low.product()+"/delete").session(session(SELLER)).with(csrf()))
            .andExpect(status().is3xxRedirection());
        assertThat(jdbc.queryForObject("SELECT deleted_at FROM products WHERE id=?",java.sql.Timestamp.class,low.product())).isNotNull();
        assertThat(jdbc.queryForObject("SELECT status FROM orders WHERE id=?",String.class,low.order())).isEqualTo("COMPLETED");
        assertThat(jdbc.queryForObject("SELECT hidden FROM reviews WHERE id=?",Boolean.class,low.review())).isFalse();
        mvc.perform(get("/product/detail/"+low.product())).andExpect(status().isNotFound());
        mvc.perform(get(publicApi())).andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(2))
            .andExpect(jsonPath("$.data.items[0].score").value(1)).andExpect(jsonPath("$.data.items[0].content").value("ONE_STAR_REVIEW_MUST_REMAIN"));
        mvc.perform(get(sellerPath())).andExpect(status().isOk()).andExpect(content().string(containsString("ONE_STAR_REVIEW_MUST_REMAIN")));
        mvc.perform(get("/product/detail/980010")).andExpect(status().isOk()).andExpect(content().string(containsString("3.0")));
        var summary=reviews.publicOverview(SELLER.id()).orElseThrow().summary();assertThat(summary.count()).isEqualTo(2);
        assertThat(summary.averageScore()).isEqualByComparingTo("3.0");
        reviews.hide(ADMIN,low.review(),"管理员确认屏蔽");
        assertThat(reviews.publicForSeller(SELLER.id(),1).total()).isEqualTo(1);
        assertThat(reviews.publicOverview(SELLER.id()).orElseThrow().summary().averageScore()).isEqualByComparingTo("5.0");
        assertThat(reviews.evidence(ADMIN,low.review()).content()).isEqualTo("ONE_STAR_REVIEW_MUST_REMAIN");
        assertThat(reviews.evidence(ADMIN,low.review()).hiddenReason()).isEqualTo("管理员确认屏蔽");
    }
    @Test void emptyDisabledAndMissingSellersHaveExplicitResults() throws Exception {
        mvc.perform(get(sellerPath())).andExpect(status().isOk()).andExpect(content().string(containsString("暂无公开评价")));
        assertThat(reviews.publicOverview(SELLER.id()).orElseThrow().summary().averageScore()).isNull();
        jdbc.update("UPDATE users SET enabled=FALSE WHERE id=?",SELLER.id());
        mvc.perform(get(sellerPath())).andExpect(status().isNotFound());mvc.perform(get(publicApi())).andExpect(status().isNotFound());
        mvc.perform(get("/product/detail/980010")).andExpect(status().isOk()).andExpect(content().string(not(containsString("查看卖家交易评价"))));
        mvc.perform(get("/seller/99999999/reviews")).andExpect(status().isNotFound());mvc.perform(get("/seller/0/reviews")).andExpect(status().isBadRequest());
    }
    @Test void publicReviewsPaginateByTimeThenIdWithTwelvePerPage() throws Exception {
        for(int i=0;i<13;i++) review(5,"PAGED_REVIEW_"+String.format("%02d",i));
        jdbc.update("UPDATE reviews SET created_at='2026-01-01 12:00:00' WHERE author_id=?",BUYER.id());
        mvc.perform(get(publicApi())).andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(13))
            .andExpect(jsonPath("$.data.items.length()").value(12)).andExpect(jsonPath("$.data.items[0].content").value("PAGED_REVIEW_12"));
        mvc.perform(get(sellerPath())).andExpect(content().string(containsString("page=2")));
        mvc.perform(get(sellerPath()).param("page","2")).andExpect(status().isOk()).andExpect(content().string(containsString("PAGED_REVIEW_00")))
            .andExpect(content().string(not(containsString("PAGED_REVIEW_12"))));
    }
    @Test void publicRoutesRejectInvalidDuplicateOrUnapprovedParameters() throws Exception {
        for(String page:List.of("0","-1","2147483648","word")) mvc.perform(get(sellerPath()).param("page",page)).andExpect(status().isBadRequest());
        mvc.perform(get(sellerPath()).param("page","1","2")).andExpect(status().isBadRequest());
        mvc.perform(get(sellerPath()).param("hidden","true")).andExpect(status().isBadRequest());
        mvc.perform(get(publicApi()).param("orderId","1")).andExpect(status().isBadRequest());
    }
    @Test void administrationAndItsCenterLinkRequireCurrentAdministratorPrivileges() throws Exception {
        mvc.perform(get("/admin/trade/reviews")).andExpect(redirectedUrl("/login?required=true"));
        mvc.perform(get("/api/admin/trade/reviews")).andExpect(status().isUnauthorized());
        for(var actor:List.of(BUYER,SELLER,OTHER)) mvc.perform(get("/admin/trade/reviews").session(session(actor))).andExpect(status().isForbidden());
        mvc.perform(get("/user/center").session(session(ADMIN))).andExpect(content().string(containsString("href=\"/admin/trade/reviews\"")));
        mvc.perform(get("/user/center").session(session(BUYER))).andExpect(content().string(not(containsString("href=\"/admin/trade/reviews\""))));
        jdbc.update("UPDATE users SET role='USER' WHERE id=?",ADMIN.id());
        mvc.perform(get("/admin/trade/reviews").session(session(ADMIN))).andExpect(status().isForbidden());
        assertThatThrownBy(()->reviews.administration(ADMIN,"all",null,1)).isInstanceOf(com.campus.market.common.exception.BusinessException.class);
    }
    @Test void administrationFiltersByVisibilityAndOrderWithoutReturningReviewBodies() throws Exception {
        var visible=review(5,"VISIBLE_BODY");var hidden=review(1,"PRIVATE_HIDDEN_BODY");reviews.hide(ADMIN,hidden.review(),"HIDDEN_REASON");
        mvc.perform(get("/api/admin/trade/reviews").session(session(ADMIN))).andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(2))
            .andExpect(jsonPath("$.data.items[0].content").doesNotExist()).andExpect(content().string(not(containsString("PRIVATE_HIDDEN_BODY"))));
        mvc.perform(get("/api/admin/trade/reviews").session(session(ADMIN)).param("visibility","hidden"))
            .andExpect(jsonPath("$.data.total").value(1)).andExpect(jsonPath("$.data.items[0].reviewId").value(hidden.review()));
        mvc.perform(get("/api/admin/trade/reviews").session(session(ADMIN)).param("visibility","visible").param("orderId",Long.toString(visible.order())))
            .andExpect(jsonPath("$.data.total").value(1)).andExpect(jsonPath("$.data.items[0].reviewId").value(visible.review()));
        mvc.perform(get("/admin/trade/reviews").session(session(ADMIN))).andExpect(status().isOk())
            .andExpect(content().string(containsString("/admin/trade/reviews/"+hidden.review()))).andExpect(header().string("Cache-Control","no-store"));
    }
    @Test void administrationPaginationPreservesTheAppliedFilterAndEscapesTitles() throws Exception {
        for(int i=0;i<13;i++) {var f=review(5,"评价");reviews.hide(ADMIN,f.review(),"筛选测试");}
        jdbc.update("UPDATE orders SET title_snapshot=? WHERE buyer_id=?","<img src=x onerror=alert(1)>",BUYER.id());
        mvc.perform(get("/admin/trade/reviews").session(session(ADMIN)).param("visibility","hidden"))
            .andExpect(status().isOk()).andExpect(content().string(containsString("visibility=hidden")))
            .andExpect(content().string(containsString("page=2"))).andExpect(content().string(containsString("&lt;img")));
        mvc.perform(get("/api/admin/trade/reviews").session(session(ADMIN)).param("visibility","hidden").param("page","2"))
            .andExpect(jsonPath("$.data.items.length()").value(1));
    }
    @Test void administrationRejectsInvalidFiltersAndInjectedFields() throws Exception {
        for(String visibility:List.of("unknown","hidden' OR 1=1","TRUE")) mvc.perform(get("/api/admin/trade/reviews").session(session(ADMIN)).param("visibility",visibility)).andExpect(status().isBadRequest());
        for(String id:List.of("0","-1","1.5","word")) mvc.perform(get("/admin/trade/reviews").session(session(ADMIN)).param("orderId",id)).andExpect(status().isBadRequest());
        mvc.perform(get("/admin/trade/reviews").session(session(ADMIN)).param("orderId","1","2")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/admin/trade/reviews").session(session(ADMIN)).param("hiddenBy","1")).andExpect(status().isBadRequest());
        mvc.perform(get("/admin/trade/reviews").session(session(ADMIN)).param("page","0")).andExpect(status().isBadRequest());
    }
    @Test void administratorCanNavigateToEvidenceAndHideWithCsrfWhileKeepingOriginalEvidence() throws Exception {
        var f=review(5,"<script>ORIGINAL_EVIDENCE</script>");String route="/admin/trade/reviews/"+f.review();
        mvc.perform(get(route).session(session(ADMIN))).andExpect(status().isOk()).andExpect(content().string(containsString("返回评价列表")))
            .andExpect(content().string(containsString("&lt;script&gt;ORIGINAL_EVIDENCE&lt;/script&gt;")));
        mvc.perform(post(route+"/hide").session(session(ADMIN)).contentType("application/x-www-form-urlencoded").param("reason","屏蔽测试")).andExpect(status().isForbidden());
        mvc.perform(post(route+"/hide").session(session(ADMIN)).with(csrf()).contentType("application/x-www-form-urlencoded").param("reason","屏蔽测试"))
            .andExpect(redirectedUrl(route));
        mvc.perform(get(sellerPath())).andExpect(status().isOk()).andExpect(content().string(not(containsString("ORIGINAL_EVIDENCE"))));
        mvc.perform(get(route).session(session(ADMIN))).andExpect(status().isOk()).andExpect(content().string(containsString("ORIGINAL_EVIDENCE")))
            .andExpect(content().string(containsString("屏蔽测试")));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM trade_moderation_logs WHERE review_id=? AND action='HIDE_REVIEW'",Long.class,f.review())).isEqualTo(1);
    }
}
