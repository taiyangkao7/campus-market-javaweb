package com.campus.market.module.user.controller;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.auth.SessionUser;
import com.campus.market.common.exception.BusinessException;
import com.campus.market.common.page.PageRequest;
import com.campus.market.common.status.Role;
import com.campus.market.module.user.service.AdminUserService;

/** 后台用户管理：/admin/** 由认证拦截器强制管理员角色，普通用户 403。 */
@Controller
public class AdminUserController {
    private final AdminUserService users;

    public AdminUserController(AdminUserService users) { this.users = users; }

    @GetMapping("/admin/user/list")
    public String list(@RequestParam(required = false) String keyword,
                       @RequestParam(required = false) String role,
                       @RequestParam(required = false) String enabled,
                       @RequestParam(required = false) Integer page, Model model) {
        Role roleFilter = parseRole(role);
        Boolean enabledFilter = parseEnabled(enabled);
        model.addAttribute("pageTitle", "用户管理");
        model.addAttribute("activeNav", "admin-user");
        model.addAttribute("page", users.list(keyword, roleFilter, enabledFilter, PageRequest.of(page, null)));
        model.addAttribute("roles", Role.values());
        model.addAttribute("keyword", keyword == null ? "" : keyword);
        model.addAttribute("selectedRole", roleFilter == null ? "" : roleFilter.name());
        model.addAttribute("selectedEnabled", enabledFilter == null ? "" : String.valueOf(enabledFilter));
        return "admin/user-list";
    }

    @PostMapping("/admin/user/{id}/enable")
    public String enable(@PathVariable long id, RedirectAttributes redirect) {
        users.enable(id);
        redirect.addFlashAttribute("successMessage", "账号已启用，该用户现在可以重新登录。");
        return "redirect:/admin/user/list";
    }

    @PostMapping("/admin/user/{id}/disable")
    public String disable(@PathVariable long id, HttpServletRequest request, RedirectAttributes redirect) {
        try {
            users.disable(id, currentUserId(request));
            redirect.addFlashAttribute("successMessage", "账号已停用，该用户当前会话已失效。");
        } catch (BusinessException conflict) {
            redirect.addFlashAttribute("errorMessage",
                    "不能停用自己，也不能停用最后一个启用中的管理员。");
        }
        return "redirect:/admin/user/list";
    }

    private long currentUserId(HttpServletRequest request) {
        Object current = request.getAttribute("currentUser");
        if (current instanceof SessionUser user) { return user.id(); }
        throw new BusinessException(ErrorCode.LOGIN_REQUIRED);
    }

    private static Role parseRole(String role) {
        if (role == null || role.isBlank()) { return null; }
        try { return Role.valueOf(role.strip()); } catch (IllegalArgumentException ignored) { return null; }
    }

    private static Boolean parseEnabled(String enabled) {
        if (enabled == null || enabled.isBlank()) { return null; }
        return Boolean.valueOf(enabled.strip());
    }
}
