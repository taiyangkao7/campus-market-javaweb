package com.campus.market.module.statistics.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.exception.BusinessException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.campus.market.module.statistics.dto.StatisticsChartSummary;
import com.campus.market.module.statistics.repository.StatisticsChartRepository;

/**
 * 统计展示的计算层。图表口径：
 * 1. 每天上架商铺数 = 当天新建过商品的卖家去重数；
 * 2. 每天成交商品数 = 售出时间（缺失回退创建时间）落在当天的商品数；
 * 3. 近 N 天缺日补 0，保证柱状图横轴连续。
 * 只统计已建表的数据，不编造任何数字。
 */
@Service
@Transactional(readOnly = true)
public class AdminStatisticsService {
    /** 图表默认展示最近 14 天。 */
    public static final int DEFAULT_DAYS = 14;

    private final StatisticsChartRepository repository;
    private final Clock clock;

    @Autowired
    public AdminStatisticsService(StatisticsChartRepository repository) {
        this(repository, Clock.systemDefaultZone());
    }

    public AdminStatisticsService(StatisticsChartRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    /** 清零时间，用于页面提示「统计自某时刻起」。 */
    public Timestamp resetAt() {
        return repository.lastResetAt();
    }

    /** 清空统计：记录一次清零时间点，之前的记录不再计入；商品数据本身不动。 */
    @Transactional
    public void reset(Long operatorId) {
        repository.recordReset(operatorId);
    }

    public StatisticsChartSummary chart() {
        return chart(DEFAULT_DAYS);
    }

    public StatisticsChartSummary chart(int days) {
        int span = Math.max(1, Math.min(days, 90));
        LocalDate today = LocalDate.now(clock);
        return chartBetween(today.minusDays(span - 1L), today);
    }

    /**
     * 自定义起止日期（含首尾），最多 90 天。结束日期不能晚于今天，开始不能晚于结束。
     * 与固定档位共用同一套口径：上架按创建时间、成交按售出时间，缺日补 0。
     */
    public StatisticsChartSummary chartBetween(LocalDate from, LocalDate to) {
        LocalDate today = LocalDate.now(clock);
        LocalDate end = to == null ? today : (to.isAfter(today) ? today : to);
        LocalDate start = from == null ? end.minusDays(DEFAULT_DAYS - 1L) : from;
        if (start.isAfter(end)) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT);
        }
        long span = ChronoUnit.DAYS.between(start, end) + 1;
        if (span > 90) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT);
        }
        List<String> labels = new ArrayList<>((int) span);
        List<StatisticsChartSummary.DailyShopAndSold> daily = new ArrayList<>((int) span);
        for (LocalDate day = start; !day.isAfter(end); day = day.plusDays(1)) {
            labels.add(day.toString());
            daily.add(new StatisticsChartSummary.DailyShopAndSold(day.toString(),
                    repository.sellerCountOn(day), repository.soldCountOn(day)));
        }
        long productTotal = repository.totalProducts();
        long soldProducts = repository.totalSold();
        // 统一成交率口径：分母 = 清零后新商品 + 清零后成交的旧商品，
        // 避免旧商品清零后成交却不在 productTotal 里，导致成交率超过 100%。
        long rateBase = productTotal + repository.soldProductsCreatedBeforeReset();
        BigDecimal rate = rateBase == 0
                ? BigDecimal.ZERO.setScale(1)
                : BigDecimal.valueOf(soldProducts * 100L).divide(BigDecimal.valueOf(rateBase), 1, RoundingMode.HALF_UP);
        StatisticsChartSummary.Totals totals = new StatisticsChartSummary.Totals(
                repository.totalSellers(),
                productTotal,
                soldProducts,
                repository.countByTradeStatus("ON_SALE"),
                repository.countByTradeStatus("ORDERED"),
                repository.countByTradeStatus("OFF_SHELF"),
                rate);
        return new StatisticsChartSummary(List.copyOf(labels), List.copyOf(daily), totals);
    }
}
