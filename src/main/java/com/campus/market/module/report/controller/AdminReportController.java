package com.campus.market.module.report.controller;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.auth.SessionManager;
import com.campus.market.common.exception.BusinessException;
import com.campus.market.module.report.service.AdminReportService;

/** 后台举报受理：/admin/** 由认证拦截器强制管理员角色。 */
@Controller
public class AdminReportController {
    private final AdminReportService reports;
    private final SessionManager sessions;

    public AdminReportController(AdminReportService reports, SessionManager sessions) {
        this.reports = reports;
        this.sessions = sessions;
    }

    /** 管理员证据入口：商品删除/下架后，仍可在后台查看留言原文（普通用户入口已 404）。 */
    @GetMapping("/admin/report/message/{id}")
    public String messageEvidence(@PathVariable long id,
                                  jakarta.servlet.http.HttpServletRequest request,
                                  Model model) {
        var evidence = reports.messageEvidence(sessions.require(request), id);
        model.addAttribute("pageTitle", "留言证据");
        model.addAttribute("activeNav", "admin-report");
        model.addAttribute("evidence", evidence);
        return "admin/message-detail";
    }

    @GetMapping("/admin/report/list")
    public String list(@RequestParam(required = false) String status, Model model) {
        model.addAttribute("pageTitle", "举报受理");
        model.addAttribute("activeNav", "admin-report");
        model.addAttribute("rows", reports.list(status));
        model.addAttribute("selectedStatus", status == null ? "" : status);
        return "admin/report-list";
    }

    @PostMapping("/admin/report/{id}/handle")
    public String handle(@PathVariable long id,
                         @RequestParam(required = false) String decision,
                         @RequestParam(required = false) String note,
                         jakarta.servlet.http.HttpServletRequest request,
                         RedirectAttributes redirect) {
        try {
            reports.handle(sessions.require(request), id, decision, note);
            redirect.addFlashAttribute("successMessage", "举报已受理，处理人与时间已留痕。");
        } catch (BusinessException exception) {
            if (exception.error() == ErrorCode.STATE_CONFLICT) {
                redirect.addFlashAttribute("errorMessage", "这条举报已被处理，请刷新后查看最新状态。");
            } else {
                redirect.addFlashAttribute("errorMessage", "请选择处理结果并填写不超过300字的处理说明。");
            }
        }
        return "redirect:/admin/report/list";
    }

    /** 举报处置：下架被举报商品并标记该举报为已处理（同一事务）。 */
    @PostMapping("/admin/report/{id}/handle-and-block")
    public String handleAndBlock(@PathVariable long id,
                                 @RequestParam(required = false) String note,
                                 jakarta.servlet.http.HttpServletRequest request,
                                 RedirectAttributes redirect) {
        try {
            reports.handleAndBlock(sessions.require(request), id, note);
            redirect.addFlashAttribute("successMessage", "已下架该商品并标记举报为已处理；未完成订单已关闭并留痕。");
        } catch (BusinessException exception) {
            String message = switch (exception.error()) {
                case STATE_CONFLICT -> "这条举报或该商品的状态已变化，请刷新后重试。";
                case FORBIDDEN, LOGIN_REQUIRED -> "你的权限不够。";
                case NOT_FOUND -> "举报或商品不存在。";
                default -> "请填写不超过300字的下架原因。";
            };
            redirect.addFlashAttribute("errorMessage", message);
        }
        return "redirect:/admin/report/list";
    }
}
