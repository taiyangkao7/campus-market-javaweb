package com.campus.market.module.user.controller;

import java.io.IOException;
import java.util.Map;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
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
import com.campus.market.common.auth.PublicEndpoint;
import com.campus.market.common.auth.SessionManager;
import com.campus.market.common.exception.BusinessException;
import com.campus.market.common.web.ErrorResponder;
import com.campus.market.common.web.FormSupport;
import com.campus.market.module.user.dto.LoginForm;
import com.campus.market.module.user.dto.RegisterForm;
import com.campus.market.module.user.service.UserAccountService;

@Controller
public class AuthController {
    private final UserAccountService accounts;
    private final SessionManager sessions;
    private final ErrorResponder errors;

    public AuthController(UserAccountService accounts, SessionManager sessions, ErrorResponder errors) {
        this.accounts = accounts;
        this.sessions = sessions;
        this.errors = errors;
    }

    @InitBinder("registerForm")
    void registerFields(WebDataBinder binder) {
        FormSupport.allow(binder, "account", "password", "confirmPassword", "nickname", "contact", "_csrf");
    }

    @InitBinder("loginForm")
    void loginFields(WebDataBinder binder) { FormSupport.allow(binder, "account", "password", "_csrf"); }

    @PublicEndpoint
    @GetMapping("/register")
    public String registerPage(HttpServletRequest request, Model model) {
        if (sessions.current(request) != null) { return "redirect:/user/center"; }
        model.addAttribute("pageTitle", "注册");
        model.addAttribute("registerForm", new RegisterForm());
        return "auth/register";
    }

    @PublicEndpoint
    @GetMapping("/login")
    public String loginPage(HttpServletRequest request, Model model) {
        if (sessions.current(request) != null) { return "redirect:/user/center"; }
        model.addAttribute("pageTitle", "登录");
        model.addAttribute("loginForm", new LoginForm());
        return "auth/login";
    }

    @PublicEndpoint
    @PostMapping(value = "/auth/register", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    public ModelAndView register(@Valid @ModelAttribute("registerForm") RegisterForm form, BindingResult binding,
                                Model model, HttpServletRequest request, HttpServletResponse response,
                                RedirectAttributes redirect) throws IOException {
        Map<String, String> fields = FormSupport.fields(binding);
        ErrorCode code = ErrorCode.INVALID_ARGUMENT;
        try {
            if (fields.isEmpty()) {
                String recoveryCode=accounts.register(form);
                redirect.addFlashAttribute("recoveryCode",recoveryCode);
                redirect.addFlashAttribute("successMessage", "注册成功，请使用新账号登录");
                return new ModelAndView("redirect:/login");
            }
        } catch (BusinessException exception) {
            if (exception.error() != ErrorCode.STATE_CONFLICT) { throw exception; }
            fields.put("account", "账号已被使用，请更换账号");
            code = ErrorCode.STATE_CONFLICT;
        } finally { form.clearSecrets(); }
        return FormSupport.invalid("auth/register", "注册", fields, code, model, errors, request, response);
    }

    @PublicEndpoint
    @PostMapping(value = "/auth/login", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    public ModelAndView login(@Valid @ModelAttribute("loginForm") LoginForm form, BindingResult binding,
                             Model model, HttpServletRequest request, HttpServletResponse response) throws IOException {
        Map<String, String> fields = FormSupport.fields(binding);
        ErrorCode code = ErrorCode.INVALID_ARGUMENT;
        try {
            if (fields.isEmpty()) {
                sessions.establish(request, accounts.authenticate(form));
                return new ModelAndView("redirect:/user/center");
            }
        } catch (BusinessException exception) {
            if (exception.error() != ErrorCode.INVALID_CREDENTIALS) { throw exception; }
            fields.put("form", exception.error().message());
            code = exception.error();
        } finally { form.clearSecrets(); }
        return FormSupport.invalid("auth/login", "登录", fields, code, model, errors, request, response);
    }

    @PostMapping("/auth/logout")
    public String logout(HttpServletRequest request, RedirectAttributes redirect) {
        sessions.invalidate(request);
        redirect.addFlashAttribute("successMessage", "已安全退出登录");
        return "redirect:/login";
    }
}
