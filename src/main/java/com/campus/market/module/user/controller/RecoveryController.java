package com.campus.market.module.user.controller;

import java.io.IOException;
import jakarta.servlet.http.*;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.auth.*;
import com.campus.market.common.web.*;
import com.campus.market.module.user.dto.*;
import com.campus.market.module.user.service.AccountRecoveryService;

@Controller
public class RecoveryController {
    private final AccountRecoveryService recovery;
    private final SessionManager sessions;
    private final ErrorResponder errors;
    public RecoveryController(AccountRecoveryService recovery,SessionManager sessions,ErrorResponder errors) {
        this.recovery=recovery; this.sessions=sessions; this.errors=errors;
    }
    @InitBinder("recoveryForm") void resetFields(WebDataBinder binder) { FormSupport.allow(binder,"account","recoveryCode","password","confirmPassword","_csrf"); }
    @InitBinder("issueForm") void issueFields(WebDataBinder binder) { FormSupport.allow(binder,"password","_csrf"); }
    @ModelAttribute void privatePage(HttpServletResponse response) {
        response.setHeader("Cache-Control","no-store"); response.setHeader("Referrer-Policy","no-referrer");
    }
    @PublicEndpoint @GetMapping("/forgot-password")
    public String resetPage(Model model) {
        model.addAttribute("pageTitle","忘记密码"); model.addAttribute("recoveryForm",new RecoveryForm()); return "auth/recovery";
    }
    @PublicEndpoint @PostMapping(value="/auth/reset-password",consumes=MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    public ModelAndView reset(@Valid @ModelAttribute("recoveryForm") RecoveryForm form,BindingResult binding,Model model,
            HttpServletRequest request,HttpServletResponse response,RedirectAttributes redirect) throws IOException {
        var fields=FormSupport.fields(binding,request);
        var code=ErrorCode.INVALID_ARGUMENT;
        try {
            if(fields.isEmpty()) {
                if(recovery.reset(form)) {
                    sessions.invalidate(request);
                    redirect.addFlashAttribute("successMessage","密码已重置，请使用新密码登录。原恢复码已失效，登录后请重新领取。");
                    return new ModelAndView("redirect:/login");
                }
                code=ErrorCode.INVALID_CREDENTIALS;
                fields.put("form","账号或恢复码无效、已过期，或尝试次数过多，请检查后稍后重试。");
            }
        } finally { form.clearSecrets(); }
        return FormSupport.invalid("auth/recovery","忘记密码",fields,code,model,errors,request,response);
    }
    @GetMapping("/user/security")
    public String security(Model model) { model.addAttribute("pageTitle","账号安全"); model.addAttribute("activeNav","center"); model.addAttribute("issueForm",new RecoveryIssueForm()); return "user/security"; }
    @PostMapping(value="/user/security/recovery-code",consumes=MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    public ModelAndView issue(@Valid @ModelAttribute("issueForm") RecoveryIssueForm form,BindingResult binding,Model model,
            HttpServletRequest request,HttpServletResponse response) throws IOException {
        var fields=FormSupport.fields(binding,request);
        var code=ErrorCode.INVALID_ARGUMENT;
        model.addAttribute("activeNav","center");
        try {
            if(fields.isEmpty()) {
                var issued=recovery.issue(sessions.require(request),form);
                if(issued.isPresent()) {
                    model.addAttribute("recoveryCode",issued.get()); model.addAttribute("pageTitle","账号安全");
                    return new ModelAndView("user/security",model.asMap());
                }
                code=ErrorCode.INVALID_CREDENTIALS;
                fields.put("form","当前密码校验失败或尝试次数过多，请检查后稍后重试。");
            }
        } finally { form.clearSecrets(); }
        return FormSupport.invalid("user/security","账号安全",fields,code,model,errors,request,response);
    }
}
