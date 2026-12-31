package com.campus.market.module.statistics.controller;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import java.sql.Timestamp;
import java.time.format.DateTimeFormatter;
import com.campus.market.common.api.ApiResponse;
import com.campus.market.common.auth.SessionKeys;
import com.campus.market.common.auth.SessionUser;
import com.campus.market.module.statistics.dto.StatisticsChartSummary;
import com.campus.market.module.statistics.service.AdminStatisticsService;
import jakarta.servlet.http.HttpSession;

/**
 * 统计展示：页面公开（拦截器对 /admin/statistics/** 显式放行，进站前不登录也能查看）；
 * 「清空统计」是写操作，只允许管理员，且必须带 CSRF。
 */
@Controller
public class AdminStatisticsController {
    private final AdminStatisticsService statistics;

    public AdminStatisticsController(AdminStatisticsService statistics) { this.statistics = statistics; }

    @GetMapping("/admin/statistics")
    public String overview(@RequestParam(name = "days", defaultValue = "14") int days,
                           @RequestParam(name = "from", required = false) String from,
                           @RequestParam(name = "to", required = false) String to,
                           Model model) {
        int span = Math.max(1, Math.min(days, 90));
        java.time.LocalDate start = parseDate(from);
        java.time.LocalDate end = parseDate(to);
        boolean custom = start != null && end != null;
        model.addAttribute("pageTitle", "统计展示");
        model.addAttribute("activeNav", "admin-statistics");
        model.addAttribute("days", span);
        model.addAttribute("fromText", custom ? start.toString() : "");
        model.addAttribute("toText", custom ? end.toString() : "");
        model.addAttribute("chart", custom ? statistics.chartBetween(start, end) : statistics.chart(span));
        Timestamp resetAt = statistics.resetAt();
        model.addAttribute("resetAtText", resetAt == null ? null
                : resetAt.toLocalDateTime().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")));
        return "admin/statistics";
    }

    /** 图表数据接口：同页面上方卡片与柱状图共用同一份口径。 */
    @GetMapping("/admin/statistics/chart-data")
    @ResponseBody
    public ApiResponse<StatisticsChartSummary> chartData(@RequestParam(name = "days", defaultValue = "14") int days,
                                                        @RequestParam(name = "from", required = false) String from,
                                                        @RequestParam(name = "to", required = false) String to) {
        java.time.LocalDate start = parseDate(from);
        java.time.LocalDate end = parseDate(to);
        if (start != null && end != null) { return ApiResponse.success(statistics.chartBetween(start, end)); }
        return ApiResponse.success(statistics.chart(days));
    }

    private static java.time.LocalDate parseDate(String value) {
        if (value == null || value.isBlank()) { return null; }
        try { return java.time.LocalDate.parse(value.strip()); } catch (java.time.format.DateTimeParseException invalid) { return null; }
    }

    /** 清空统计：只记录清零时间点，不删除任何商品；仅管理员可操作。 */
    @PostMapping("/admin/statistics/reset")
    public String reset(@RequestParam(name = "days", defaultValue = "14") int days,
                        HttpSession session, RedirectAttributes redirect) {
        SessionUser user = (SessionUser) session.getAttribute(SessionKeys.CURRENT_USER);
        statistics.reset(user == null ? null : user.id());
        redirect.addAttribute("days", Math.max(1, Math.min(days, 90)));
        redirect.addFlashAttribute("successMessage", "统计已清空，之后产生的新数据会重新计入。");
        return "redirect:/admin/statistics";
    }
}
