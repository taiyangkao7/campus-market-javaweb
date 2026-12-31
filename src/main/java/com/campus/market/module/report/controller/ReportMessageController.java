package com.campus.market.module.report.controller;

import jakarta.validation.Valid;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.auth.SessionManager;
import com.campus.market.common.exception.BusinessException;
import com.campus.market.module.message.service.ProductMessageService;
import com.campus.market.module.report.dto.ReportForm;
import com.campus.market.module.report.service.MessageReportService;
import jakarta.servlet.http.HttpServletRequest;

/** 举报一条商品留言。 */
@Controller
public class ReportMessageController {
    private final ProductMessageService messages;
    private final MessageReportService reports;
    private final SessionManager sessions;

    public ReportMessageController(ProductMessageService messages, MessageReportService reports,
                                   SessionManager sessions) {
        this.messages = messages;
        this.reports = reports;
        this.sessions = sessions;
    }

    @GetMapping("/message/{id}/report")
    public String form(@PathVariable long id, Model model, HttpServletRequest request) {
        sessions.require(request);
        var message = messages.requireReportable(id);
        model.addAttribute("pageTitle", "举报留言");
        model.addAttribute("activeNav", "products");
        model.addAttribute("message", message);
        model.addAttribute("reportForm", new ReportForm());
        return "report/message-form";
    }

    @PostMapping("/message/{id}/report")
    public String submit(@PathVariable long id, @Valid @ModelAttribute("reportForm") ReportForm form,
                         BindingResult binding, Model model, HttpServletRequest request,
                         RedirectAttributes redirect) {
        var actor = sessions.require(request);
        var message = messages.requireReportable(id);
        if (binding.hasErrors()) {
            model.addAttribute("pageTitle", "举报留言");
            model.addAttribute("message", message);
            model.addAttribute("fieldErrors", binding.getFieldErrors().stream()
                    .collect(java.util.stream.Collectors.toMap(e -> e.getField(), e -> e.getDefaultMessage(), (a, b) -> a)));
            return "report/message-form";
        }
        try {
            reports.submit(actor, id, form.getReason(), form.getCategory());
            redirect.addFlashAttribute("successMessage", "留言举报已提交，管理员核实后会处理。");
        } catch (BusinessException exception) {
            if (exception.error() == ErrorCode.STATE_CONFLICT) {
                redirect.addFlashAttribute("errorMessage", "你已经举报过这条留言，等待管理员处理即可。");
            } else {
                throw exception;
            }
        }
        return "redirect:/product/detail/" + message.productId();
    }
}
