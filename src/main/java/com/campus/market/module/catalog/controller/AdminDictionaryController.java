package com.campus.market.module.catalog.controller;

import java.util.Map;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import com.campus.market.module.catalog.service.AdminDictionaryService;
import com.campus.market.module.catalog.service.AdminDictionaryService.Kind;

/** 后台分类 / 校园区域管理：/admin/** 由认证拦截器强制管理员角色。 */
@Controller
public class AdminDictionaryController {
    private final AdminDictionaryService dictionaries;

    public AdminDictionaryController(AdminDictionaryService dictionaries) { this.dictionaries = dictionaries; }

    @GetMapping({"/admin/category/list", "/admin/area/list"})
    public String list(HttpServletRequest request, Model model) {
        Kind kind = kindOf(request);
        model.addAttribute("pageTitle", kind.label() + "管理");
        model.addAttribute("activeNav", kind == Kind.CATEGORY ? "admin-category" : "admin-area");
        model.addAttribute("kindLabel", kind.label());
        model.addAttribute("basePath", kind.basePath());
        model.addAttribute("maxNameLength", kind.maxNameLength());
        model.addAttribute("rows", dictionaries.rows(kind));
        return "admin/dictionary-list";
    }

    @PostMapping({"/admin/category/new", "/admin/area/new"})
    public String create(HttpServletRequest request, @RequestParam(required = false) String name,
                         RedirectAttributes redirect) {
        Kind kind = kindOf(request);
        Map<String, String> errors = dictionaries.validate(kind, name, null);
        if (!errors.isEmpty()) {
            redirect.addFlashAttribute("errorMessage", errors.get("name"));
            return redirectTo(kind);
        }
        dictionaries.create(kind, name);
        redirect.addFlashAttribute("successMessage", "已新增" + kind.label() + "「" + name.strip() + "」。");
        return redirectTo(kind);
    }

    @PostMapping({"/admin/category/{id}/rename", "/admin/area/{id}/rename"})
    public String rename(HttpServletRequest request, @PathVariable long id,
                         @RequestParam(required = false) String name, RedirectAttributes redirect) {
        Kind kind = kindOf(request);
        Map<String, String> errors = dictionaries.validate(kind, name, id);
        if (!errors.isEmpty()) {
            redirect.addFlashAttribute("errorMessage", errors.get("name"));
            return redirectTo(kind);
        }
        dictionaries.rename(kind, id, name);
        redirect.addFlashAttribute("successMessage", "已改名为「" + name.strip() + "」。");
        return redirectTo(kind);
    }

    @PostMapping({"/admin/category/{id}/enable", "/admin/area/{id}/enable"})
    public String enable(HttpServletRequest request, @PathVariable long id, RedirectAttributes redirect) {
        return toggle(request, id, true, redirect);
    }

    @PostMapping({"/admin/category/{id}/disable", "/admin/area/{id}/disable"})
    public String disable(HttpServletRequest request, @PathVariable long id, RedirectAttributes redirect) {
        return toggle(request, id, false, redirect);
    }

    @PostMapping({"/admin/category/{id}/delete", "/admin/area/{id}/delete"})
    public String delete(HttpServletRequest request, @PathVariable long id, RedirectAttributes redirect) {
        Kind kind = kindOf(request);
        String rejected = dictionaries.remove(kind, id);
        if (rejected == null) {
            redirect.addFlashAttribute("successMessage", "已删除" + kind.label() + "。");
        } else {
            redirect.addFlashAttribute("errorMessage", rejected);
        }
        return redirectTo(kind);
    }

    private String toggle(HttpServletRequest request, long id, boolean enabled, RedirectAttributes redirect) {
        Kind kind = kindOf(request);
        dictionaries.setEnabled(kind, id, enabled);
        redirect.addFlashAttribute("successMessage", (enabled ? "已启用" : "已停用") + kind.label() + "。停用后前台筛选与发布表单不再出现该项。");
        return redirectTo(kind);
    }

    private static String redirectTo(Kind kind) { return "redirect:" + kind.listPath(); }

    private static Kind kindOf(HttpServletRequest request) {
        return request.getRequestURI().contains("/area/") ? Kind.AREA : Kind.CATEGORY;
    }
}
