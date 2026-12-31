package com.campus.market.module.statistics.dto;

import java.math.BigDecimal;
import java.util.List;

/** 统计页图表数据，字段名即前端 ECharts 取值路径，保持稳定便于测试断言。 */
public record StatisticsChartSummary(List<String> days,
                                     List<DailyShopAndSold> dailyShopAndSold,
                                     Totals totals) {

    /** 一天的商铺与成交，date 为 yyyy-MM-dd，与 days 一一对应。 */
    public record DailyShopAndSold(String date, long shops, long sold) { }

    public record Totals(long shopTotal,
                         long productTotal,
                         long soldProducts,
                         long onSaleProducts,
                         long orderedProducts,
                         long offShelfProducts,
                         BigDecimal soldRate) { }
}
