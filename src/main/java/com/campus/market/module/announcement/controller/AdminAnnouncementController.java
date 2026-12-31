package com.campus.market.module.announcement.controller;

import java.util.Map;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import com.campus.market.common.page.PageRequest;
import com.campus.market.common.status.AnnouncementStatus;
import com.campus.market.module.announcement.service.AdminAnnouncementService;
import com.campus.market.module.announcement.service.AdminAnnouncementService.Form;

/** 后台公告管理：/admin/** 由认证拦截器强制管理员角色。 */
@Controller
public class AdminAnnouncementController {
    private final AdminAnnouncementService announcements;

    public AdminAnnouncementController(AdminAnnouncementService announcements) { this.announcements = announcements; }

    @GetMapping("/admin/announcement/list")
    public String list(@RequestParam(required = false) String status,
                       @RequestParam(required = false) Integer page, Model model) {
        AnnouncementStatus filter = parseStatus(status);
        model.addAttribute("pageTitle", "公告管理");
        model.addAttribute("activeNav", "admin-announcement");
        model.addAttribute("page", announcements.list(filter, PageRequest.of(page, null)));
        model.addAttribute("statuses", AnnouncementStatus.values());
        model.addAttribute("selectedStatus", filter == null ? "" : filter.name());
        return "admin/announcement-list";
    }

    @GetMapping("/admin/announcement/new")
    public String createForm(Model model) {
        return renderForm(model, new Form("", ""), Map.of(), 0L, null);
    }

    @PostMapping("/admin/announcement/new")
    public String create(@ModelAttribute("form") Form form, Model model, RedirectAttributes redirect) {
        Map<String, String> errors = announcements.validate(form);
        if (!errors.isEmpty()) { return renderForm(model, form, errors, 0L, null); }
        announcements.create(form);
        redirect.addFlashAttribute("successMessage", "公告草稿已创建，发布后访客才能看到。");
        return "redirect:/admin/announcement/list";
    }

    @GetMapping("/admin/announcement/{id}/edit")
    public String editForm(@PathVariable long id, Model model) {
        var detail = announcements.detail(id);
        return renderForm(model, announcements.editForm(id), Map.of(), id, detail.status());
    }

    @PostMapping("/admin/announcement/{id}/edit")
    public String update(@PathVariable long id, @ModelAttribute("form") Form form, Model model,
                         RedirectAttributes redirect) {
        Map<String, String> errors = announcements.validate(form);
        if (!errors.isEmpty()) {
            return renderForm(model, form, errors, id, announcements.detail(id).status());
        }
        announcements.update(id, form);
        redirect.addFlashAttribute("successMessage", "公告内容已更新。");
        return "redirect:/admin/announcement/list";
    }

    @PostMapping("/admin/announcement/{id}/publish")
    public String publish(@PathVariable long id, RedirectAttributes redirect) {
        announcements.publish(id);
        redirect.addFlashAttribute("successMessage", "公告已发布，访客现在可以看到。");
        return "redirect:/admin/announcement/list";
    }

    @PostMapping("/admin/announcement/{id}/unpublish")
    public String unpublish(@PathVariable long id, RedirectAttributes redirect) {
        announcements.unpublish(id);
        redirect.addFlashAttribute("successMessage", "公告已撤回为草稿，访客不再可见。");
        return "redirect:/admin/announcement/list";
    }

    @PostMapping("/admin/announcement/{id}/delete")
    public String delete(@PathVariable long id, RedirectAttributes redirect) {
        announcements.delete(id);
        redirect.addFlashAttribute("successMessage", "公告已删除。");
        return "redirect:/admin/announcement/list";
    }

    private String renderForm(Model model, Form form, Map<String, String> errors, long editId,
                              AnnouncementStatus status) {
        boolean creating = editId == 0L;
        model.addAttribute("pageTitle", creating ? "新建公告" : "编辑公告");
        model.addAttribute("activeNav", "admin-announcement");
        model.addAttribute("form", form);
        model.addAttribute("fieldErrors", errors);
        model.addAttribute("creating", creating);
        model.addAttribute("editId", editId);
        model.addAttribute("currentStatus", status);
        return "admin/announcement-form";
    }

    private static AnnouncementStatus parseStatus(String status) {
        if (status == null || status.isBlank()) { return null; }
        try { return AnnouncementStatus.valueOf(status.strip()); } catch (IllegalArgumentException ignored) { return null; }
    }
}
