package com.campus.market;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import com.campus.market.module.catalog.dto.ProductSearch;
import java.math.BigDecimal;
import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:catalog_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("preview")
@Transactional
class PublicCatalogIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @Test void realOrderModuleEnablesPurchaseAndPersistsTheReceipt() throws Exception {
        var session=new org.springframework.mock.web.MockHttpSession();
        session.setAttribute(com.campus.market.common.auth.SessionKeys.CURRENT_USER,
                new com.campus.market.common.auth.SessionUser(101,"同学甲",com.campus.market.common.status.Role.USER));
        mvc.perform(get("/product/detail/1").session(session))
                .andExpect(content().string(containsString("action=\"/product/1/purchase\"")));
        mvc.perform(post("/product/1/purchase").session(session)
                .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf())
                .contentType("application/x-www-form-urlencoded"))
                .andExpect(redirectedUrl("/user/orders"));
        org.assertj.core.api.Assertions.assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM orders WHERE product_id=1 AND buyer_id=101 AND status='PENDING_CONFIRMATION'",Long.class)).isEqualTo(1);
    }

    @BeforeEach
    void fixtures() {
        jdbc.update("INSERT INTO users(id, account, password_hash, nickname, contact) VALUES(100,'seller_only','private-hash','发布同学','never-public-contact'),(101,'buyer_one','private-hash','同学甲',NULL),(102,'buyer_two','private-hash','同学乙',NULL)");
        for (int id = 1; id <= 13; id++) {
            jdbc.update("""
                INSERT INTO products(id,seller_id,title,category_id,area_id,price,description,course_name,major,edition,audit_status,trade_status,published_at)
                VALUES(?,100,?,1,1,18,'完整教材及课堂笔记','高等数学','计算机','第八版','APPROVED','ON_SALE','2026-01-01 12:00:00')
                """, id, "高数教材 " + id);
        }
        jdbc.update("INSERT INTO products(id,seller_id,title,category_id,area_id,price,description,audit_status,trade_status,published_at) VALUES(14,100,'键盘',2,2,80,'无线连接','APPROVED','ON_SALE','2026-01-01 12:00:00'),(15,100,'100%_! 配套练习',1,1,25,'练习册','APPROVED','ON_SALE','2026-01-01 12:00:00')");
        String[] audits = {"PENDING", "REJECTED", "BLOCKED", "APPROVED", "APPROVED", "APPROVED"};
        String[] trades = {"ON_SALE", "ON_SALE", "ON_SALE", "ORDERED", "SOLD", "OFF_SHELF"};
        for (int i = 0; i < audits.length; i++) jdbc.update("INSERT INTO products(id,seller_id,title,category_id,area_id,price,description,audit_status,trade_status) VALUES(?,100,'隐藏商品',1,1,18,'不可公开',?,?)", 20 + i, audits[i], trades[i]);
        jdbc.update("INSERT INTO favorites(user_id,product_id) VALUES(101,1),(102,1),(101,2),(102,2),(101,20),(102,20)");
        jdbc.update("INSERT INTO announcements(id,title,content,status,published_at) VALUES(1,'已发布公告','公告正文','PUBLISHED','2026-01-01 12:00:00'),(2,'草稿秘密','不能公开','DRAFT',NULL),(3,'未来发布','不能提前公开','PUBLISHED','2099-01-01 00:00:00')");
    }

    @Test void publicListingHasTwelvePerPageAndStableOrder() throws Exception {
        mvc.perform(get("/api/public/products")).andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(15))
                .andExpect(jsonPath("$.data.size").value(12)).andExpect(jsonPath("$.data.items.length()").value(12))
                .andExpect(jsonPath("$.data.items[0].id").value(15)).andExpect(jsonPath("$.data.items[11].id").value(4))
                .andExpect(jsonPath("$.data.totalPages").value(2)).andExpect(jsonPath("$.data.hasNext").value(true));
        mvc.perform(get("/api/public/products").param("page", "2")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[*].id").value(contains(3, 2, 1))).andExpect(jsonPath("$.data.hasNext").value(false));
        jdbc.update("UPDATE products SET published_at='2026-02-01 12:00:00' WHERE id=1");
        mvc.perform(get("/api/public/products")).andExpect(jsonPath("$.data.items[0].id").value(1));
    }

    @Test void allFiltersCombineAndPriceBoundariesAreInclusive() throws Exception {
        mvc.perform(get("/api/public/products").param("keyword", "  高数  ").param("categoryId", "1")
                .param("areaId", "1").param("minPrice", "18.00").param("maxPrice", "18.00")
                .param("courseName", "数学").param("major", "计算机").param("edition", "八版").param("page", "2"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(13))
                .andExpect(jsonPath("$.data.items.length()").value(1)).andExpect(jsonPath("$.data.items[0].id").value(1));
        mvc.perform(get("/api/public/products").param("keyword", "高数").param("areaId", "2"))
                .andExpect(jsonPath("$.data.total").value(0));
        mvc.perform(get("/api/public/products").param("keyword", "课堂笔记"))
                .andExpect(jsonPath("$.data.total").value(13));
    }

    @Test void everyHiddenStateIsDeniedEvenWithVisibilityParameters() throws Exception {
        for (int id = 20; id <= 25; id++) {
            mvc.perform(get("/product/detail/" + id)).andExpect(status().isNotFound());
            mvc.perform(get("/api/public/products/" + id)).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value(40400));
        }
        mvc.perform(get("/api/public/products").param("auditStatus", "PENDING").param("tradeStatus", "SOLD").param("sellerId", "100"))
                .andExpect(jsonPath("$.data.total").value(15)).andExpect(content().string(not(containsString("隐藏商品"))));
    }

    @Test void visibilityIsRecheckedAfterStatusChanges() throws Exception {
        mvc.perform(get("/product/detail/1")).andExpect(status().isOk());
        jdbc.update("UPDATE products SET trade_status='ORDERED' WHERE id=1");
        mvc.perform(get("/product/detail/1")).andExpect(status().isNotFound());
        mvc.perform(get("/api/public/products")).andExpect(jsonPath("$.data.total").value(14));
    }

    @Test void popularUsesDistinctFavoritesAndStableTiesAndStillFilters() throws Exception {
        mvc.perform(get("/api/public/products").param("sort", "popular"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(15))
                .andExpect(jsonPath("$.data.items[0].id").value(2)).andExpect(jsonPath("$.data.items[1].id").value(1))
                .andExpect(jsonPath("$.data.items[0].favoriteCount").value(2)).andExpect(jsonPath("$.data.items[2].id").value(15));
        jdbc.update("DELETE FROM favorites WHERE product_id=2 AND user_id=102");
        mvc.perform(get("/api/public/products").param("sort", "popular")).andExpect(jsonPath("$.data.items[0].id").value(1));
        mvc.perform(get("/api/public/products").param("sort", "popular").param("categoryId", "2"))
                .andExpect(jsonPath("$.data.items.length()").value(1)).andExpect(jsonPath("$.data.items[0].id").value(14));
    }

    @Test void malformedInputsAre400AndUnknownValidIdsReturnEmpty() throws Exception {
        String[][] invalid = {{"page","0"},{"page","2147483648"},{"page","word"},{"categoryId","-1"},{"areaId","x"},
                {"minPrice","-0.01"},{"maxPrice","1.234"},{"maxPrice","100000000"},{"sort","price desc"},{"keyword","x".repeat(81)},
                {"courseName","x".repeat(81)},{"edition","x".repeat(41)}};
        for (String[] pair : invalid) mvc.perform(get("/api/public/products").param(pair[0], pair[1]))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(40000));
        mvc.perform(get("/api/public/products").param("minPrice","25").param("maxPrice","10")).andExpect(status().isBadRequest());
        mvc.perform(get("/product/list").param("page", "0")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/public/products").param("categoryId", "99999")).andExpect(jsonPath("$.data.total").value(0));
        mvc.perform(get("/api/public/products/0")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/public/products/9999")).andExpect(status().isNotFound());
    }

    @Test void sqlWildcardsAreLiteralAndInjectionDoesNotChangeQuery() throws Exception {
        mvc.perform(get("/api/public/products").param("keyword", "%_!"))
                .andExpect(jsonPath("$.data.total").value(1)).andExpect(jsonPath("$.data.items[0].id").value(15));
        mvc.perform(get("/api/public/products").param("keyword", "' OR 1=1 --"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(0));
    }

    @Test void publicDtoExcludesPrivateFieldsAndHtmlEscapesStoredContent() throws Exception {
        jdbc.update("UPDATE products SET title=?, description=?, image_path=? WHERE id=1", "<script>alert(1)</script>", "<img src=x onerror=alert(1)>", "https://outside.test/tracker.png");
        mvc.perform(get("/api/public/products/1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.contact").doesNotExist()).andExpect(jsonPath("$.data.passwordHash").doesNotExist())
                .andExpect(jsonPath("$.data.sellerId").doesNotExist()).andExpect(jsonPath("$.data.account").doesNotExist())
                .andExpect(jsonPath("$.data.imageUrl").value("/images/product-placeholder.svg"))
                .andExpect(content().string(not(containsString("never-public-contact"))));
        mvc.perform(get("/product/detail/1")).andExpect(status().isOk())
                .andExpect(content().string(containsString("&lt;script&gt;"))).andExpect(content().string(not(containsString("<img src=x"))));
    }

    @Test void missingImageAndUnsafePathsUsePlaceholder() throws Exception {
        for (String path : new String[]{"", "javascript:alert(1)", "//outside.test/a.png", "/images/../secret.png", "/images/a.png?tracker=1", "/uploads/untrusted.svg"}) {
            jdbc.update("UPDATE products SET image_path=? WHERE id=1", path);
            mvc.perform(get("/api/public/products/1")).andExpect(jsonPath("$.data.imageUrl").value("/images/product-placeholder.svg"));
        }
        mvc.perform(get("/images/product-placeholder.svg")).andExpect(status().isOk());
    }

    @Test void htmlPaginationKeepsAllFiltersAndUsesActualDetailLinks() throws Exception {
        String html = mvc.perform(get("/product/list").param("keyword","高数").param("categoryId","1")
                .param("areaId","1").param("minPrice","18").param("maxPrice","18")
                .param("courseName","数学").param("major","计算机").param("edition","八版").param("sort","popular"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(html).contains("rel=\"next\"", "page=2", "keyword=%E9%AB%98%E6%95%B0", "categoryId=1", "areaId=1",
                "minPrice=18", "maxPrice=18", "courseName=", "major=", "edition=", "sort=popular", "/product/detail/1");
        var query = new ProductSearch(1L, "C++ & 数学", new BigDecimal("1"), null, 1L, 1, "popular", "a+b", null, null);
        assertThat(query.url("/product/list", 2)).contains("keyword=C%2B%2B+%26+%E6%95%B0%E5%AD%A6", "courseName=a%2Bb", "page=2");
    }

    @Test void emptyAndOutOfRangePagesHaveRecoveryLinks() throws Exception {
        mvc.perform(get("/product/list").param("keyword", "不存在的搜索词")).andExpect(status().isOk())
                .andExpect(content().string(containsString("暂无符合条件的商品"))).andExpect(content().string(containsString("清除筛选")));
        mvc.perform(get("/product/list").param("page", "2147483647")).andExpect(status().isOk())
                .andExpect(content().string(containsString("这一页没有商品"))).andExpect(content().string(containsString("返回第一页")));
    }

    @Test void announcementsOnlyExposePublishedAndNotFutureOrDraft() throws Exception {
        mvc.perform(get("/api/public/announcements")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1)).andExpect(jsonPath("$.data.items[0].id").value(1));
        mvc.perform(get("/announcement/list")).andExpect(status().isOk()).andExpect(content().string(not(containsString("草稿秘密"))));
        mvc.perform(get("/announcement/detail/1")).andExpect(status().isOk());
        for (int id : new int[]{2, 3, 99}) {
            mvc.perform(get("/announcement/detail/" + id)).andExpect(status().isNotFound());
            mvc.perform(get("/api/public/announcements/" + id)).andExpect(status().isNotFound());
        }
        jdbc.update("UPDATE announcements SET status='DRAFT' WHERE id=1");
        mvc.perform(get("/announcement/detail/1")).andExpect(status().isNotFound());
        mvc.perform(get("/")).andExpect(status().isOk()).andExpect(content().string(not(containsString("已发布公告" + "</strong>"))));
    }

    @Test void announcementBodyIsEscapedAndPaginationIsStable() throws Exception {
        jdbc.update("UPDATE announcements SET content=? WHERE id=1", "<script>alert(1)</script>\n第二行");
        mvc.perform(get("/announcement/detail/1")).andExpect(content().string(containsString("&lt;script&gt;")))
                .andExpect(content().string(not(containsString("<script>alert(1)"))));
        for (int id=10;id<23;id++) jdbc.update("INSERT INTO announcements(id,title,content,status,published_at) VALUES(?, '通知', '内容', 'PUBLISHED', '2026-01-01 12:00:00')", id);
        mvc.perform(get("/api/public/announcements")).andExpect(jsonPath("$.data.items.length()").value(12))
                .andExpect(jsonPath("$.data.items[0].id").value(22)).andExpect(jsonPath("$.data.total").value(14));
        mvc.perform(get("/announcement/list").param("page","2")).andExpect(status().isOk()).andExpect(content().string(containsString("上一页")));
        mvc.perform(get("/api/public/announcements").param("page","0")).andExpect(status().isBadRequest());
    }

    /** C 已交付举报落库（V011 + ProductReportSubmission 实现），入口不再显示「暂未开放」。 */
    @Test void reportEntryIsOpenAndPersistsSubmission() throws Exception {
        var session=new org.springframework.mock.web.MockHttpSession();
        session.setAttribute(com.campus.market.common.auth.SessionKeys.CURRENT_USER,
                new com.campus.market.common.auth.SessionUser(101,"同学甲",com.campus.market.common.status.Role.USER));
        mvc.perform(get("/product/1/report").session(session)).andExpect(status().isOk())
                .andExpect(content().string(not(containsString("举报功能暂未开放"))))
                .andExpect(content().string(containsString("name=\"reason\"")));
        mvc.perform(post("/product/1/report").session(session)
                .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf())
                .contentType("application/x-www-form-urlencoded").param("reason","虚假描述"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/product/list"));
        org.assertj.core.api.Assertions.assertThat(
                jdbc.queryForObject("SELECT COUNT(*) FROM product_reports WHERE product_id = 1 AND reporter_id = 101", Integer.class))
                .isEqualTo(1);
    }

    @Test void announcementPublicationAndWithdrawalRefreshEveryPublicEntry() throws Exception {
        // Change stored state only: this verifies A's readers, not C's admin workflow.
        for(String state:new String[]{"DRAFT","PUBLISHED","DRAFT"}) {
            jdbc.update("UPDATE announcements SET status=?,published_at='2026-01-01 12:00:00' WHERE id=2",state);
            boolean visible=state.equals("PUBLISHED");
            for(String path:new String[]{"/","/announcement/list","/api/public/announcements"}) {
                String body=mvc.perform(get(path)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
                if(visible) assertThat(body).contains("草稿秘密"); else assertThat(body).doesNotContain("草稿秘密");
            }
            for(String path:new String[]{"/announcement/detail/2","/api/public/announcements/2"})
                mvc.perform(get(path)).andExpect(status().is(visible ? 200 : 404));
        }
        jdbc.update("UPDATE announcements SET status='DRAFT'");
        mvc.perform(get("/announcement/list")).andExpect(content().string(containsString("暂无已发布公告")));
        mvc.perform(get("/api/public/announcements")).andExpect(jsonPath("$.data.total").value(0));
    }
}
