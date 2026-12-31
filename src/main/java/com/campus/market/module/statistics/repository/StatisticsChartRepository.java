package com.campus.market.module.statistics.repository;

import java.time.LocalDate;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * 统计图表的 SQL 口径集中在这里，避免散落在服务层。
 * 只统计真实存在的数据：商品表 products 由 V003 建立；订单表尚未落地，
 * 因此"交易成功"暂以 products.trade_status = 'SOLD' 为口径，订单模块上线后再细化。
 *
 * 2026-10-19 组长验收 #6 修正：成交改按「售出时间」口径 COALESCE(sold_at, created_at)，
 * 清空统计后旧商品的新成交也会计入；日成交按售出时间归类，不再按创建日期。
 */
@Repository
public class StatisticsChartRepository {
    private final JdbcTemplate jdbc;

    public StatisticsChartRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public long countOf(String sql) {
        Long value = jdbc.queryForObject(sql, Long.class);
        return value == null ? 0 : value;
    }

    /**
     * 带参数的计数。注意 {@code queryForObject(sql, args..., Long.class)} 这个重载在只有
     * 一个参数时会把 Long.class 误当成参数，必须显式交给 queryForObject(String, Object[], Class)。
     */
    public long countOf(String sql, Object... args) {
        Long value = jdbc.queryForObject(sql, args, Long.class);
        return value == null ? 0 : value;
    }

    /** 上架/商品口径：明确排除的商品不计入；清零时间之前创建的商品不计入。 */
    private static final String IN_SCOPE = " excluded_from_stats = FALSE AND created_at > COALESCE("
            + "(SELECT MAX(reset_at) FROM statistics_reset), TIMESTAMP '1970-01-02 00:00:00') ";

    /** 成交口径：按售出时间过滤（缺失回退创建时间），清零前的成交不计入、清零后的新成交计入。 */
    private static final String SOLD_SCOPE = " excluded_from_stats = FALSE AND trade_status = 'SOLD'"
            + " AND COALESCE(sold_at, created_at) > COALESCE("
            + "(SELECT MAX(reset_at) FROM statistics_reset), TIMESTAMP '1970-01-02 00:00:00') ";

    /** 最后一次统计清零时间；从未清零时为 null。 */
    public Timestamp lastResetAt() {
        return jdbc.queryForObject("SELECT MAX(reset_at) FROM statistics_reset", Timestamp.class);
    }

    /** 记录一次清零（仅管理员可调用）。 */
    @Transactional
    public void recordReset(Long operatorId) {
        jdbc.update("INSERT INTO statistics_reset (reset_at, reset_by) VALUES (CURRENT_TIMESTAMP(6), ?)", operatorId);
    }

    /** 某一天上架商铺数：当天创建过商品的卖家去重计数。 */
    public long sellerCountOn(LocalDate day) {
        return countOf("SELECT COUNT(DISTINCT seller_id) FROM products WHERE " + IN_SCOPE
                + " AND created_at >= ? AND created_at < ?", day, day.plusDays(1));
    }

    /** 某一天成交商品数：售出时间（缺失回退创建时间）落在当天的商品数。 */
    public long soldCountOn(LocalDate day) {
        return countOf("SELECT COUNT(*) FROM products WHERE " + SOLD_SCOPE
                + " AND COALESCE(sold_at, created_at) >= ? AND COALESCE(sold_at, created_at) < ?",
                day, day.plusDays(1));
    }

    public long totalSellers() {
        return countOf("SELECT COUNT(DISTINCT seller_id) FROM products WHERE " + IN_SCOPE);
    }

    public long totalProducts() {
        return countOf("SELECT COUNT(*) FROM products WHERE " + IN_SCOPE);
    }

    /** 成交总数：售出时间口径，清零后旧商品的新成交也计入。 */
    public long totalSold() {
        return countOf("SELECT COUNT(*) FROM products WHERE " + SOLD_SCOPE);
    }

    /**
     * 成交落库：标记商品已售出并写入售出时间（幂等，已售出的不覆盖首次售出时间）。
     * 订单模块落地前，统计口径以 products.trade_status = 'SOLD' 判定成交；任何把商品置为
     * SOLD 的路径都必须走这里（或自行同步写 sold_at），否则清零后旧商品的新成交会因回退到
     * created_at 而漏算（组长验收 #6）。
     */
    public int markSold(long productId) {
        return jdbc.update("UPDATE products SET trade_status = 'SOLD', "
                + "sold_at = COALESCE(sold_at, CURRENT_TIMESTAMP(6)) WHERE id = ?", productId);
    }

    /** 成交率口径统一：清零后成交、但创建于清零之前的商品数（计入 totalSold 但不计入 totalProducts）。 */
    public long soldProductsCreatedBeforeReset() {
        return countOf("SELECT COUNT(*) FROM products WHERE excluded_from_stats = FALSE"
                + " AND trade_status = 'SOLD'"
                + " AND sold_at > COALESCE((SELECT MAX(reset_at) FROM statistics_reset), TIMESTAMP '1970-01-02 00:00:00')"
                + " AND created_at <= COALESCE((SELECT MAX(reset_at) FROM statistics_reset), TIMESTAMP '1970-01-02 00:00:00')");
    }

    public long countByTradeStatus(String status) {
        return countOf("SELECT COUNT(*) FROM products WHERE " + IN_SCOPE + " AND trade_status = ?", status);
    }

    /** 批量取卖家与成交的日序列：两个口径的分组字段不同，拆两条 SQL 后按天合并。 */
    public SellerAndSold[] dailyRows(int days, LocalDate today) {
        LocalDate start = today.minusDays(days - 1L);
        LocalDate end = today.plusDays(1);
        // 上架商铺：按创建日期归类。day 在 H2 2.x 是保留字，别名统一用 stats_day（MySQL 同样可用）。
        Map<LocalDate, Long> shops = new HashMap<>();
        jdbc.query("SELECT DATE(created_at) AS stats_day, COUNT(DISTINCT seller_id) AS shops "
                + "FROM products WHERE " + IN_SCOPE + " AND created_at >= ? AND created_at < ? GROUP BY DATE(created_at)",
                rs -> { shops.put(rs.getDate("stats_day").toLocalDate(), rs.getLong("shops")); }, start, end);
        // 成交：按售出时间归类（缺失回退创建时间）。
        Map<LocalDate, Long> sold = new HashMap<>();
        jdbc.query("SELECT DATE(COALESCE(sold_at, created_at)) AS stats_day, COUNT(*) AS sold "
                + "FROM products WHERE " + SOLD_SCOPE
                + " AND COALESCE(sold_at, created_at) >= ? AND COALESCE(sold_at, created_at) < ? "
                + "GROUP BY DATE(COALESCE(sold_at, created_at))",
                rs -> { sold.put(rs.getDate("stats_day").toLocalDate(), rs.getLong("sold")); }, start, end);
        List<SellerAndSold> rows = new ArrayList<>();
        for (LocalDate day = start; !day.isAfter(today); day = day.plusDays(1)) {
            rows.add(new SellerAndSold(day, shops.getOrDefault(day, 0L), sold.getOrDefault(day, 0L)));
        }
        return rows.toArray(new SellerAndSold[0]);
    }

    public record SellerAndSold(LocalDate day, long shops, long sold) { }
}
