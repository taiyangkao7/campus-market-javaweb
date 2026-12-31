package com.campus.market.module.announcement.controller;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import com.campus.market.common.auth.PublicEndpoint;
import com.campus.market.common.api.ApiResponse;
import com.campus.market.common.page.PageResult;
import com.campus.market.module.catalog.dto.PageNavigation;
import com.campus.market.module.announcement.dto.PublicAnnouncement;
import com.campus.market.module.announcement.service.PublicAnnouncementService;

@Controller
@PublicEndpoint
public class PublicAnnouncementController {
    private final PublicAnnouncementService announcements;
    public PublicAnnouncementController(PublicAnnouncementService announcements) { this.announcements = announcements; }
    @GetMapping("/announcement/list")
    public String list(@RequestParam(required = false) Integer page, Model model) {
        var result = announcements.list(page);
        model.addAttribute("pageTitle", "校园公告"); model.addAttribute("activeNav", "announcements");
        model.addAttribute("result", result);
        model.addAttribute("navigation", PageNavigation.of(result, number -> "/announcement/list?page=" + number));
        return "announcement/list";
    }
    @GetMapping("/announcement/detail/{id}")
    public String detail(@PathVariable long id, Model model) {
        var announcement = announcements.detail(id);
        model.addAttribute("pageTitle", announcement.title()); model.addAttribute("activeNav", "announcements");
        model.addAttribute("announcement", announcement);
        return "announcement/detail";
    }
    @ResponseBody @GetMapping("/api/public/announcements")
    public ApiResponse<PageResult<PublicAnnouncement>> api(@RequestParam(required = false) Integer page) { return ApiResponse.success(announcements.list(page)); }
    @ResponseBody @GetMapping("/api/public/announcements/{id}")
    public ApiResponse<PublicAnnouncement> apiDetail(@PathVariable long id) { return ApiResponse.success(announcements.detail(id)); }
}
