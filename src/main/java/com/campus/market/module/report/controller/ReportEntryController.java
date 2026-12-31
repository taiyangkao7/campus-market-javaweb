package com.campus.market.module.report.controller;

import java.io.IOException;
import java.util.Objects;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.auth.SessionManager;
import com.campus.market.common.exception.BusinessException;
import com.campus.market.common.web.ErrorResponder;
import com.campus.market.common.web.FormSupport;
import com.campus.market.module.catalog.service.PublicProductService;
import com.campus.market.module.report.dto.ReportForm;
import com.campus.market.module.report.integration.ProductReportSubmission;

/** A owns these HTML routes; C owns persistence, JSON APIs and admin processing. */
@Controller
public class ReportEntryController {
    private final PublicProductService products;
    private final SessionManager sessions;
    private final ObjectProvider<ProductReportSubmission> submissions;
    private final ErrorResponder errors;

    public ReportEntryController(PublicProductService products, SessionManager sessions,
            ObjectProvider<ProductReportSubmission> submissions, ErrorResponder errors) {
        this.products=products; this.sessions=sessions; this.submissions=submissions; this.errors=errors;
    }

    @InitBinder("reportForm")
    void fields(WebDataBinder binder) { FormSupport.allow(binder,"reason","category","_csrf"); }

    @GetMapping("/product/{id}/report")
    public String form(@PathVariable long id, HttpServletRequest request, Model model) {
        sessions.require(request);
        page(id,model);
        model.addAttribute("reportForm",new ReportForm());
        return "report/form";
    }

    @PostMapping(value="/product/{id}/report", consumes=MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    public ModelAndView submit(@PathVariable long id, @Valid @ModelAttribute("reportForm") ReportForm form,
            BindingResult binding, Model model, HttpServletRequest request, HttpServletResponse response,
            RedirectAttributes redirect) throws IOException {
        var actor=sessions.require(request);
        // Recheck public visibility on POST. C must also check under its transaction lock.
        page(id,model);
        var fields=FormSupport.fields(binding,request);
        var code=ErrorCode.INVALID_ARGUMENT;
        if(fields.isEmpty()) {
            var service=submissions.getIfAvailable();
            if(service==null) {
                code=ErrorCode.MODULE_UNAVAILABLE;
                fields.put("form","举报功能暂未开放，请稍后再试。此次填写尚未提交。");
            } else {
                try {
                    var receipt=Objects.requireNonNull(service.submit(actor,id,form.getReason(),form.getCategory()));
                    redirect.addFlashAttribute("successMessage","举报已提交，编号 " + receipt.reportId() + "，请等待管理员处理。");
                    return new ModelAndView("redirect:/product/list");
                } catch(BusinessException exception) {
                    if(exception.error()!=ErrorCode.STATE_CONFLICT) throw exception;
                    code=ErrorCode.STATE_CONFLICT;
                    fields.put("form","你对此商品已有待处理举报，请等待管理员处理，无需重复提交。");
                }
            }
        }
        return FormSupport.invalid("report/form","举报商品",fields,code,model,errors,request,response);
    }

    private void page(long id, Model model) {
        model.addAttribute("product",products.detail(id));
        model.addAttribute("pageTitle","举报商品");
        model.addAttribute("activeNav","products");
        model.addAttribute("reportAvailable",submissions.getIfAvailable()!=null);
    }
}
