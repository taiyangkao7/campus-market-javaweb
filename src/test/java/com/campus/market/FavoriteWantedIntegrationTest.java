package com.campus.market;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import com.campus.market.common.auth.*;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.exception.BusinessException;
import com.campus.market.common.status.*;
import com.campus.market.module.favorite.service.FavoriteService;
import com.campus.market.module.wanted.service.WantedService;
import com.campus.market.module.wanted.dto.*;
import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

@SpringBootTest(properties="spring.datasource.url=jdbc:h2:mem:a5_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc @ActiveProfiles("preview")
class FavoriteWantedIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired FavoriteService favorites;
    @Autowired WantedService wanted;
    @Autowired PlatformTransactionManager transactions;
    static final SessionUser A=new SessionUser(910001,"同学甲",Role.USER);
    static final SessionUser B=new SessionUser(910002,"同学乙",Role.USER);
    static final SessionUser ADMIN=new SessionUser(910003,"管理员",Role.ADMIN);
    @BeforeEach void fixtures() {
        jdbc.update("DELETE FROM product_messages"); jdbc.update("DELETE FROM favorites"); jdbc.update("DELETE FROM wanted_posts");
        jdbc.update("DELETE FROM products"); jdbc.update("DELETE FROM users");
        jdbc.update("UPDATE categories SET enabled=TRUE"); jdbc.update("UPDATE meeting_areas SET enabled=TRUE");
        jdbc.update("INSERT INTO users(id,account,password_hash,nickname,contact,role) VALUES(910001,'a5_one','unusable','同学甲','private-contact-a','USER'),(910002,'a5_two','unusable','同学乙','private-contact-b','USER'),(910003,'a5_admin','unusable','管理员',NULL,'ADMIN')");
        for(int id=1;id<=15;id++) jdbc.update("INSERT INTO products(id,seller_id,title,category_id,area_id,price,description,audit_status) VALUES(?,910002,?,1,1,10,'公开描述','APPROVED')",id,"好物 "+id);
    }
    MockHttpSession session(SessionUser user) { var session=new MockHttpSession(); session.setAttribute(SessionKeys.CURRENT_USER,user); return session; }
    WantedForm form() {
        var form=new WantedForm(); form.setTitle("求购高数教材"); form.setCategoryId(1L); form.setAreaId(1L);
        form.setBudget(new BigDecimal("30.00")); form.setDescription("需要第八版\n可以有笔记"); return form;
    }
    long create() { return wanted.create(A,form()).wantedId(); }
    void business(Runnable action,ErrorCode code) { assertThatThrownBy(action::run).isInstanceOfSatisfying(BusinessException.class,e->assertThat(e.error()).isEqualTo(code)); }

    @Test void privatePagesAndWritesRequireLoginAndCsrf() throws Exception {
        for(String path:List.of("/user/favorites","/user/wanted","/wanted/new")) mvc.perform(get(path)).andExpect(status().is3xxRedirection());
        mvc.perform(get("/api/user/favorites")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/wanted/create").with(csrf()).contentType("application/json").content(json.writeValueAsString(form()))).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/favorites/add").session(session(A)).contentType("application/json").content("{\"productId\":1}")).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value(40301));
        mvc.perform(post("/api/wanted/create").session(session(A)).contentType("application/json").content(json.writeValueAsString(form()))).andExpect(status().isForbidden());
    }
    @Test void favoriteAddRemoveAreIdempotentAndDrivePublicCounts() throws Exception {
        for(int n=0;n<2;n++) mvc.perform(post("/api/favorites/add").session(session(A)).with(csrf()).contentType("application/json").content("{\"productId\":1}")).andExpect(status().isOk()).andExpect(jsonPath("$.data.favorited").value(true));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM favorites",Long.class)).isEqualTo(1);
        mvc.perform(get("/api/public/products/1")).andExpect(jsonPath("$.data.favoriteCount").value(1));
        favorites.add(B,1);
        for(int n=0;n<2;n++) favorites.remove(A,1);
        assertThat(favorites.mine(B,1).total()).isEqualTo(1);
        mvc.perform(get("/api/public/products/1")).andExpect(jsonPath("$.data.favoriteCount").value(1));
    }
    @Test void favoriteIdentityCannotBeOverriddenOrOthersDeleted() throws Exception {
        favorites.add(B,1);
        mvc.perform(post("/api/favorites/remove").session(session(A)).with(csrf()).contentType("application/json").content("{\"productId\":1}")).andExpect(status().isOk());
        assertThat(favorites.mine(B,1).total()).isEqualTo(1);
        mvc.perform(post("/api/favorites/add").session(session(A)).with(csrf()).contentType("application/json").content("{\"productId\":1,\"userId\":910002}")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/user/favorites").session(session(A)).param("userId","910002")).andExpect(jsonPath("$.data.total").value(0));
    }
    @Test void hiddenFavoritesRetainOnlySafePlaceholderData() throws Exception {
        String[] audits={"PENDING","REJECTED","BLOCKED","APPROVED","APPROVED","APPROVED"};
        String[] trades={"ON_SALE","ON_SALE","ON_SALE","ORDERED","SOLD","OFF_SHELF"};
        for(int n=0;n<audits.length;n++) {
            int id=n+1; favorites.add(A,id);
            jdbc.update("UPDATE products SET title='SECRET_HIDDEN_TITLE',description='SECRET_HIDDEN_DESCRIPTION',audit_status=?,trade_status=? WHERE id=?",audits[n],trades[n],id);
            business(()->favorites.add(A,id),ErrorCode.NOT_FOUND);
        }
        mvc.perform(get("/api/user/favorites").session(session(A))).andExpect(jsonPath("$.data.total").value(6))
            .andExpect(jsonPath("$.data.items[0].available").value(false)).andExpect(jsonPath("$.data.items[0].title").value(nullValue()))
            .andExpect(jsonPath("$.data.items[0].price").value(nullValue())).andExpect(jsonPath("$.data.items[0].imageUrl").value(nullValue()))
            .andExpect(content().string(not(containsString("SECRET_HIDDEN"))));
        mvc.perform(get("/user/favorites").session(session(A))).andExpect(status().isOk()).andExpect(content().string(containsString("失效收藏"))).andExpect(content().string(not(containsString("SECRET_HIDDEN"))));
        favorites.remove(A,1); assertThat(favorites.mine(A,1).total()).isEqualTo(5);
    }
    @Test void favoritePaginationIsStableAndRecoversEmptyPage() throws Exception {
        for(int id=1;id<=13;id++) favorites.add(A,id);
        jdbc.update("UPDATE favorites SET created_at='2026-01-01 12:00:00'");
        mvc.perform(get("/api/user/favorites").session(session(A))).andExpect(jsonPath("$.data.size").value(12)).andExpect(jsonPath("$.data.items.length()").value(12)).andExpect(jsonPath("$.data.items[0].productId").value(13));
        mvc.perform(get("/api/user/favorites").session(session(A)).param("page","2")).andExpect(jsonPath("$.data.items[0].productId").value(1));
        mvc.perform(get("/user/favorites").session(session(A)).param("page","999")).andExpect(status().isOk()).andExpect(content().string(containsString("返回第一页")));
        mvc.perform(get("/api/user/favorites").session(session(A)).param("page","0")).andExpect(status().isBadRequest());
    }
    @Test void concurrentFavoriteAddsBothSucceedButOnlyOneRowExists() throws Exception {
        try(var pool=Executors.newFixedThreadPool(2)) {
            var gate=new CountDownLatch(1);
            var tasks=List.of(pool.submit(()->{gate.await();return favorites.add(A,1);}),pool.submit(()->{gate.await();return favorites.add(A,1);}));
            gate.countDown(); for(var task:tasks) assertThat(task.get(10,TimeUnit.SECONDS).favorited()).isTrue();
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM favorites",Long.class)).isEqualTo(1);
    }
    @Test void favoriteInputAndWriteMethodsAreValidated() throws Exception {
        for(String body:List.of("{}","{\"productId\":0}","{\"productId\":-1}","{\"productId\":\"bad\"}")) mvc.perform(post("/api/favorites/add").session(session(A)).with(csrf()).contentType("application/json").content(body)).andExpect(status().isBadRequest());
        mvc.perform(get("/favorites/1/add").session(session(A))).andExpect(status().isMethodNotAllowed());
        mvc.perform(post("/favorites/1/add").session(session(A)).with(csrf())).andExpect(redirectedUrl("/product/detail/1"));
        mvc.perform(post("/favorites/1/remove").session(session(A)).with(csrf()).param("fromList","true").param("page","2")).andExpect(redirectedUrl("/user/favorites?page=2"));
    }
    @Test void wantedCreateAndUpdateUseCurrentUserAndKeepContactsPrivate() throws Exception {
        var response=mvc.perform(post("/api/wanted/create").session(session(A)).with(csrf()).contentType("application/json").content(json.writeValueAsString(form())))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("OPEN")).andReturn();
        long id=json.readTree(response.getResponse().getContentAsString()).path("data").path("wantedId").asLong();
        var changed=form(); changed.setTitle("  更新后的教材  "); wanted.update(A,id,changed);
        mvc.perform(get("/api/public/wanted/"+id)).andExpect(jsonPath("$.data.title").value("更新后的教材")).andExpect(jsonPath("$.data.ownerNickname").value("同学甲"))
            .andExpect(jsonPath("$.data.contact").doesNotExist()).andExpect(jsonPath("$.data.userId").doesNotExist()).andExpect(content().string(not(containsString("private-contact"))));
        assertThat(wanted.mine(B,1,null).total()).isZero();
    }
    @Test void wantedValidationRejectsMissingOversizedAndMalformedAmounts() throws Exception {
        mvc.perform(post("/api/wanted/create").session(session(A)).with(csrf()).contentType("application/json").content("{}")).andExpect(status().isBadRequest());
        for(String budget:List.of("-1","1.001","100000000.00")) {
            var bad=form();bad.setBudget(new BigDecimal(budget));
            mvc.perform(post("/api/wanted/create").session(session(A)).with(csrf()).contentType("application/json").content(json.writeValueAsString(bad))).andExpect(status().isBadRequest());
        }
        var bad=form();bad.setTitle(" ");bad.setDescription("x".repeat(2001));
        mvc.perform(post("/api/wanted/create").session(session(A)).with(csrf()).contentType("application/json").content(json.writeValueAsString(bad))).andExpect(status().isBadRequest());
        var tree=json.valueToTree(form()); ((com.fasterxml.jackson.databind.node.ObjectNode)tree).put("userId",910002);
        mvc.perform(post("/api/wanted/create").session(session(A)).with(csrf()).contentType("application/json").content(tree.toString())).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM wanted_posts",Long.class)).isZero();
    }
    @Test void disabledOrMissingDictionariesBlockNewAndEditedWanted() throws Exception {
        long id=create(); jdbc.update("UPDATE meeting_areas SET enabled=FALSE WHERE id=1");
        business(()->wanted.create(A,form()),ErrorCode.INVALID_ARGUMENT);
        business(()->wanted.update(A,id,form()),ErrorCode.INVALID_ARGUMENT);
        mvc.perform(get("/wanted/detail/"+id)).andExpect(status().isOk());
        var bad=form();bad.setAreaId(999L);business(()->wanted.create(A,bad),ErrorCode.INVALID_ARGUMENT);
        assertThat(wanted.own(A,id).post().title()).isEqualTo("求购高数教材");
    }
    @Test void onlyOwnerCanEditReadPrivateOrEndWanted() throws Exception {
        long id=create();
        business(()->wanted.update(B,id,form()),ErrorCode.FORBIDDEN);
        business(()->wanted.resolve(B,id),ErrorCode.FORBIDDEN);
        business(()->wanted.close(B,id),ErrorCode.FORBIDDEN);
        mvc.perform(get("/wanted/"+id+"/edit").session(session(B))).andExpect(status().isForbidden());
        mvc.perform(post("/api/wanted/"+id+"/update").session(session(B)).with(csrf()).contentType("application/json").content(json.writeValueAsString(form()))).andExpect(status().isForbidden());
        mvc.perform(get("/api/user/wanted").session(session(B)).param("userId",Long.toString(A.id()))).andExpect(jsonPath("$.data.total").value(0));
        assertThat(wanted.own(A,id).status()).isEqualTo(WantedStatus.OPEN);
    }
    @Test void resolvedAndClosedWantedLeavePublicQueriesAndCannotReopen() throws Exception {
        long resolved=create(); wanted.resolve(A,resolved); wanted.resolve(A,resolved);
        long closed=create(); wanted.close(A,closed); var first=wanted.own(A,closed); wanted.close(A,closed);
        assertThat(wanted.own(A,closed).closedAt()).isEqualTo(first.closedAt());
        for(long id:List.of(resolved,closed)) {
            mvc.perform(get("/api/public/wanted/"+id)).andExpect(status().isNotFound());
            mvc.perform(get("/wanted/detail/"+id)).andExpect(status().isNotFound());
            business(()->wanted.update(A,id,form()),ErrorCode.STATE_CONFLICT);
        }
        business(()->wanted.resolve(A,closed),ErrorCode.STATE_CONFLICT);
        business(()->wanted.close(A,resolved),ErrorCode.STATE_CONFLICT);
        mvc.perform(get("/api/public/wanted")).andExpect(jsonPath("$.data.total").value(0));
        mvc.perform(get("/api/user/wanted").session(session(A))).andExpect(jsonPath("$.data.total").value(2));
    }
    @Test void adminCloseRechecksDatabaseRoleAndRetainsReasonWithoutReopening() throws Exception {
        long id=create();
        business(()->wanted.closeByAdmin(new SessionUser(B.id(),"伪造管理员",Role.ADMIN),id,new CloseReason("违规")),ErrorCode.FORBIDDEN);
        mvc.perform(post("/api/admin/wanted/"+id+"/close").session(session(B)).with(csrf()).contentType("application/json").content("{\"reason\":\"违规\"}")).andExpect(status().isForbidden());
        mvc.perform(post("/api/admin/wanted/"+id+"/close").session(session(ADMIN)).with(csrf()).contentType("application/json").content("{\"reason\":\"  违规测试内容  \"}")).andExpect(status().isOk()).andExpect(jsonPath("$.data.changed").value(true));
        assertThat(wanted.closeByAdmin(ADMIN,id,new CloseReason("不能覆盖第一次原因")).changed()).isFalse();
        wanted.close(A,id); // Idempotent owner close must not overwrite management evidence.
        assertThat(wanted.own(A,id).closeReason()).isEqualTo("违规测试内容");
        assertThat(jdbc.queryForObject("SELECT closed_by FROM wanted_posts WHERE id=?",Long.class,id)).isEqualTo(ADMIN.id());
        business(()->wanted.update(A,id,form()),ErrorCode.STATE_CONFLICT);
        business(()->wanted.resolve(A,id),ErrorCode.STATE_CONFLICT);
    }
    @Test void adminReasonCsrfAndOuterTransactionRollbackAreEnforced() throws Exception {
        long id=create();
        mvc.perform(post("/api/admin/wanted/"+id+"/close").session(session(ADMIN)).with(csrf()).contentType("application/json").content("{\"reason\":\"  \"}")).andExpect(status().isBadRequest());
        mvc.perform(post("/api/admin/wanted/"+id+"/close").session(session(ADMIN)).contentType("application/json").content("{\"reason\":\"违规\"}")).andExpect(status().isForbidden());
        var tx=new TransactionTemplate(transactions);
        tx.executeWithoutResult(status->{wanted.closeByAdmin(ADMIN,id,new CloseReason("回滚测试"));status.setRollbackOnly();});
        assertThat(wanted.own(A,id).status()).isEqualTo(WantedStatus.OPEN);
        assertThat(wanted.own(A,id).closeReason()).isNull();
    }
    @Test void wantedFiltersPaginationLiteralSearchAndValidationWork() throws Exception {
        for(int n=0;n<13;n++) create(); var special=form();special.setTitle("100%_! 教材");special.setBudget(new BigDecimal("18"));wanted.create(B,special);
        jdbc.update("UPDATE wanted_posts SET created_at='2026-01-01 12:00:00'");
        mvc.perform(get("/api/public/wanted").param("keyword","教材").param("categoryId","1").param("areaId","1").param("minBudget","30").param("maxBudget","30").param("page","2"))
            .andExpect(jsonPath("$.data.total").value(13)).andExpect(jsonPath("$.data.items.length()").value(1)).andExpect(jsonPath("$.data.size").value(12));
        mvc.perform(get("/api/public/wanted").param("keyword","%_!")).andExpect(jsonPath("$.data.total").value(1));
        mvc.perform(get("/api/public/wanted").param("keyword","' OR 1=1 --")).andExpect(jsonPath("$.data.total").value(0));
        mvc.perform(get("/api/public/wanted").param("minBudget","30").param("maxBudget","20")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/user/wanted").session(session(A)).param("status","SOLD")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/public/wanted").param("page","0")).andExpect(status().isBadRequest());
    }
    @Test void htmlFormsHaveCsrfPreserveInvalidFieldsAndEscapeContent() throws Exception {
        mvc.perform(get("/wanted/new").session(session(A))).andExpect(status().isOk()).andExpect(content().string(containsString("name=\"_csrf\"")));
        mvc.perform(post("/wanted/create").contentType("application/x-www-form-urlencoded").session(session(A)).with(csrf()).param("title","保留的标题").param("categoryId","1").param("areaId","1").param("budget","-1").param("description","需求"))
            .andExpect(status().isBadRequest()).andExpect(view().name("wanted/form")).andExpect(content().string(containsString("保留的标题")));
        mvc.perform(post("/wanted/create").contentType("application/x-www-form-urlencoded").session(session(A)).with(csrf()).param("title","标题").param("categoryId","1").param("areaId","1").param("budget","10").param("description","需求").param("status","OPEN"))
            .andExpect(status().isBadRequest());
        var unsafe=form();unsafe.setTitle("<script>alert(1)</script>");unsafe.setDescription("<img src=x onerror=alert(2)>");long id=wanted.create(A,unsafe).wantedId();
        mvc.perform(get("/wanted/detail/"+id)).andExpect(content().string(not(containsString("<script>alert(1)</script>")))).andExpect(content().string(containsString("&lt;script&gt;")));
        mvc.perform(get("/user/wanted").session(session(A))).andExpect(status().isOk()).andExpect(content().string(not(containsString("<img src=x"))));
    }
    @Test void nativeWantedCreateUpdateAndStatusFormsRedirectAfterSuccess() throws Exception {
        mvc.perform(post("/wanted/create").contentType("application/x-www-form-urlencoded").session(session(A)).with(csrf()).param("title","原生表单求购").param("categoryId","1").param("areaId","1").param("budget","20").param("description","需求"))
            .andExpect(redirectedUrl("/user/wanted"));
        long id=wanted.mine(A,1,null).items().getFirst().post().id();
        mvc.perform(get("/wanted/"+id+"/edit").session(session(A))).andExpect(status().isOk());
        mvc.perform(post("/wanted/"+id+"/update").contentType("application/x-www-form-urlencoded").session(session(A)).with(csrf()).param("title","不能伪造编号").param("categoryId","1").param("areaId","1").param("budget","22").param("description","需求").param("id","999"))
            .andExpect(status().isBadRequest());
        mvc.perform(post("/wanted/"+id+"/update").contentType("application/x-www-form-urlencoded").session(session(A)).with(csrf()).param("title","更新的求购").param("categoryId","1").param("areaId","1").param("budget","22").param("description","需求"))
            .andExpect(redirectedUrl("/user/wanted"));
        mvc.perform(post("/wanted/"+id+"/resolve").session(session(A)).with(csrf())).andExpect(redirectedUrl("/user/wanted"));
        mvc.perform(get("/wanted/"+id+"/edit").session(session(A))).andExpect(status().isConflict());
        mvc.perform(get("/wanted/"+id+"/close").session(session(A))).andExpect(status().isMethodNotAllowed());
    }
    @Test void disabledSessionsAndInternalServiceCallsCannotWrite() throws Exception {
        long id=create(); var stale=session(A); jdbc.update("UPDATE users SET enabled=FALSE WHERE id=?",A.id());
        mvc.perform(post("/api/wanted/"+id+"/close").session(stale).with(csrf())).andExpect(status().isUnauthorized());
        business(()->favorites.add(A,1),ErrorCode.LOGIN_REQUIRED);
        business(()->wanted.resolve(A,id),ErrorCode.LOGIN_REQUIRED);
        jdbc.update("UPDATE users SET enabled=FALSE WHERE id=?",ADMIN.id());
        business(()->wanted.closeByAdmin(ADMIN,id,new CloseReason("违规")),ErrorCode.LOGIN_REQUIRED);
    }
    @Test void concurrentResolveAndCloseHaveExactlyOneWinningTransition() throws Exception {
        long id=create();
        try(var pool=Executors.newFixedThreadPool(2)) {
            var gate=new CountDownLatch(1);
            var tasks=List.of(pool.submit(()->{gate.await();try {wanted.resolve(A,id);return "OK";}catch(BusinessException e){return e.error().name();}}),
                pool.submit(()->{gate.await();try {wanted.close(A,id);return "OK";}catch(BusinessException e){return e.error().name();}}));
            gate.countDown(); assertThat(List.of(tasks.get(0).get(10,TimeUnit.SECONDS),tasks.get(1).get(10,TimeUnit.SECONDS))).containsExactlyInAnyOrder("OK","STATE_CONFLICT");
        }
    }
    @Test void emptyAndMissingPagesReturnUsableResults() throws Exception {
        mvc.perform(get("/wanted/list")).andExpect(status().isOk()).andExpect(content().string(containsString("暂无符合条件的求购")));
        mvc.perform(get("/user/favorites").session(session(A))).andExpect(status().isOk()).andExpect(content().string(containsString("还没有收藏好物")));
        mvc.perform(get("/user/wanted").session(session(A))).andExpect(status().isOk()).andExpect(content().string(containsString("还没有求购记录")));
        mvc.perform(get("/api/public/wanted/99999")).andExpect(status().isNotFound());
        mvc.perform(get("/api/public/wanted/0")).andExpect(status().isBadRequest());
        assertThat(new WantedSearch("中文 & +",1L,1L,BigDecimal.ZERO,BigDecimal.TEN,1).url(2)).contains("%26","%2B","page=2","minBudget=0");
    }
}
