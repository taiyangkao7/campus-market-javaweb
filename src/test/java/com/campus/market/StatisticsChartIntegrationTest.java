package com.campus.market;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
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

import static org.assertj.core.api.Assertions.assertThat;
import java.util.regex.Matcher;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 成员C：统计页与每日上架商铺 / 成交商品柱状图。 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:statistics_chart_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("preview")
class StatisticsChartIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    static final LocalDate TODAY = LocalDate.now();

    @BeforeEach
    void seed() {
        jdbc.update("DELETE FROM product_messages");
        jdbc.update("DELETE FROM favorites");
        jdbc.update("DELETE FROM statistics_reset");
        jdbc.update("DELETE FROM announcements");
        jdbc.update("DELETE FROM products");
        jdbc.update("DELETE FROM users");
        jdbc.update("INSERT INTO users (id, account, password_hash, nickname, role, enabled) VALUES "
                + "(1, 'seller', 'x', '卖家同学', 'USER', TRUE), "
                + "(2, 'admin', 'x', '管理员', 'ADMIN', TRUE), "
                + "(3, 'buyer', 'x', '买家同学', 'USER', TRUE)");
        // 今天：卖家 1 与 3 各上架一件，其中卖家 1 的一件已成交
        product(201, 1, "高数教材", "SOLD", TODAY.atTime(9, 0));
        product(202, 3, "台灯", "ON_SALE", TODAY.atTime(10, 0));
        // 昨天：只有卖家 1 上架，未成交
        product(203, 1, "键盘", "ON_SALE", TODAY.minusDays(1).atTime(15, 0));
        // 更早：一件已售出，但不属于最近 7 天
        product(204, 3, "旧书", "SOLD", TODAY.minusDays(20).atTime(12, 0));
    }

    private void product(long id, long seller, String title, String trade, LocalDateTime createdAt) {
        jdbc.update("INSERT INTO products (id, seller_id, title, category_id, area_id, price, description, audit_status, trade_status, created_at) "
                + "VALUES (?, ?, ?, 1, 1, 10.00, '演示', 'APPROVED', ?, ?)",
                id, seller, title, trade, Timestamp.valueOf(createdAt));
    }

    MockHttpSession session(long id, Role role) {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(SessionKeys.CURRENT_USER, new SessionUser(id, "nick", role));
        return session;
    }

    @Test
    void adminSeesChartPageWithBothSeriesAndTable() throws Exception {
        mvc.perform(get("/admin/statistics").session(session(2, Role.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/statistics"))
                .andExpect(content().string(containsString("统计展示")))
                .andExpect(content().string(containsString("id=\"shop-trade-chart\"")))
                // /js/** 走内容哈希资源链，链接被改写成 /js/vendor/echarts.min-<hash>.js 形式
                .andExpect(content().string(containsString("/js/vendor/echarts.min-")))
                .andExpect(content().string(containsString("/js/admin-statistics-")))
                .andExpect(content().string(containsString(TODAY.toString())))
                .andExpect(content().string(containsString("data-endpoint=\"/admin/statistics/chart-data\"")))
                .andExpect(content().string(containsString("上架商铺")))
                .andExpect(content().string(containsString("成交商品")));
    }

    @Test
    void chartDataCountsShopsAndSalesPerDay() throws Exception {
        String body = mvc.perform(get("/admin/statistics/chart-data").param("days", "7").session(session(2, Role.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("application/json"))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.days.length()").value(7))
                .andExpect(jsonPath("$.data.dailyShopAndSold.length()").value(7))
                .andExpect(jsonPath("$.data.days[6]").value(TODAY.toString()))
                .andExpect(jsonPath("$.data.dailyShopAndSold[6].shops").value(2))
                .andExpect(jsonPath("$.data.dailyShopAndSold[6].sold").value(1))
                .andExpect(jsonPath("$.data.dailyShopAndSold[5].shops").value(1))
                .andExpect(jsonPath("$.data.dailyShopAndSold[5].sold").value(0))
                .andExpect(jsonPath("$.data.dailyShopAndSold[0].shops").value(0))
                .andExpect(jsonPath("$.data.totals.shopTotal").value(2))
                .andExpect(jsonPath("$.data.totals.productTotal").value(4))
                .andExpect(jsonPath("$.data.totals.soldProducts").value(2))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).contains("\"soldRate\":50.0");
    }

    @Test
    void emptyDataStillReturnsZeroFilledSeries() throws Exception {
        jdbc.update("DELETE FROM products");
        mvc.perform(get("/admin/statistics/chart-data").param("days", "3").session(session(2, Role.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.days.length()").value(3))
                .andExpect(jsonPath("$.data.dailyShopAndSold[0].shops").value(0))
                .andExpect(jsonPath("$.data.totals.productTotal").value(0))
                .andExpect(jsonPath("$.data.totals.soldRate").value(0.0));
    }

    @Test
    void daysParameterIsClampedToNinety() throws Exception {
        mvc.perform(get("/admin/statistics/chart-data").param("days", "365").session(session(2, Role.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.days.length()").value(90));
    }

    @Test
    void loggedInOrdinaryUserCanViewStatistics() throws Exception {
        mvc.perform(get("/admin/statistics").session(session(3, Role.USER)))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/statistics"));
        mvc.perform(get("/admin/statistics/chart-data").session(session(3, Role.USER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
    }

    @Test
    void anonymousVisitorCanViewStatisticsWithoutLogin() throws Exception {
        mvc.perform(get("/admin/statistics"))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/statistics"))
                .andExpect(content().string(containsString("id=\"shop-trade-chart\"")));
        mvc.perform(get("/admin/statistics/chart-data"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
    }

    @Test
    void otherAdminPagesStillRequireAdmin() throws Exception {
        mvc.perform(get("/admin/user/list").session(session(3, Role.USER))).andExpect(status().isForbidden());
        mvc.perform(get("/audit/list").session(session(3, Role.USER))).andExpect(status().isForbidden());
        mvc.perform(get("/admin/user/list")).andExpect(status().isFound());
    }

    @Test
    void statisticsPageExplainsTheNewRateDenominator() throws Exception {
        mvc.perform(get("/admin/statistics").session(session(2, Role.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("新发布商品 + 清零后成交的旧商品")));
    }

    @Test
    void customDateRangeReturnsContinuousDays() throws Exception {
        mvc.perform(get("/admin/statistics/chart-data")
                        .param("from", TODAY.minusDays(1).toString())
                        .param("to", TODAY.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.days.length()").value(2))
                .andExpect(jsonPath("$.data.days[0]").value(TODAY.minusDays(1).toString()))
                .andExpect(jsonPath("$.data.days[1]").value(TODAY.toString()))
                .andExpect(jsonPath("$.data.dailyShopAndSold[0].shops").value(1))
                .andExpect(jsonPath("$.data.dailyShopAndSold[1].shops").value(2))
                .andExpect(jsonPath("$.data.dailyShopAndSold[1].sold").value(1));
    }

    @Test
    void customRangePageRendersDateInputs() throws Exception {
        mvc.perform(get("/admin/statistics")
                        .param("from", TODAY.minusDays(2).toString())
                        .param("to", TODAY.toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("name=\"from\"")))
                .andExpect(content().string(containsString("name=\"to\"")))
                .andExpect(content().string(containsString(TODAY.minusDays(2).toString())));
    }

    @Test
    void invalidDateRangeIsRejected() throws Exception {
        mvc.perform(get("/admin/statistics/chart-data")
                        .param("from", TODAY.plusDays(5).toString())
                        .param("to", TODAY.plusDays(1).toString()))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/admin/statistics/chart-data")
                        .param("from", TODAY.minusDays(100).toString())
                        .param("to", TODAY.toString()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void excludedProductsStayOutOfStatistics() throws Exception {
        jdbc.update("UPDATE products SET excluded_from_stats = TRUE");
        mvc.perform(get("/admin/statistics/chart-data").param("days", "7"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totals.productTotal").value(0))
                .andExpect(jsonPath("$.data.dailyShopAndSold[6].shops").value(0));
    }

    @Test
    void resetHidesOlderDataButKeepsNewerOne() throws Exception {
        // 本用例的清零前数据必须在过去，不能依赖运行时已经过当天10点。
        jdbc.update("UPDATE products SET created_at = ? WHERE id IN (201, 202, 203, 204)",
                Timestamp.valueOf(LocalDateTime.now().minusDays(1)));
        mvc.perform(get("/admin/statistics/chart-data").param("days", "7"))
                .andExpect(jsonPath("$.data.totals.productTotal").value(4));
        mvc.perform(post("/admin/statistics/reset").session(session(2, Role.ADMIN)).with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/statistics?days=14"));
        mvc.perform(get("/admin/statistics/chart-data").param("days", "7"))
                .andExpect(jsonPath("$.data.totals.productTotal").value(0))
                .andExpect(jsonPath("$.data.dailyShopAndSold[6].shops").value(0));
        // 清零之后新上架的商品要计入
        jdbc.update("INSERT INTO products (id, seller_id, title, category_id, area_id, price, description, audit_status, trade_status, created_at) "
                + "VALUES (900, 1, '清零后新上架', 1, 1, 9.00, '新', 'APPROVED', 'ON_SALE', ?)", Timestamp.valueOf(LocalDateTime.now().plusSeconds(1)));
        mvc.perform(get("/admin/statistics/chart-data").param("days", "7"))
                .andExpect(jsonPath("$.data.totals.productTotal").value(1))
                .andExpect(jsonPath("$.data.dailyShopAndSold[6].shops").value(1));
    }

    @Test
    void resetRequiresAdminAndLogin() throws Exception {
        mvc.perform(post("/admin/statistics/reset").with(csrf()))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/login?required=true"));
        mvc.perform(post("/admin/statistics/reset").session(session(3, Role.USER)).with(csrf()))
                .andExpect(status().isForbidden());
    }
}
