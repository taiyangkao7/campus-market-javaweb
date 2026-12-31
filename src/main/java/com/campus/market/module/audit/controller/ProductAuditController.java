package com.campus.market.module.audit.controller;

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
import com.campus.market.common.status.AuditStatus;
import com.campus.market.module.audit.service.ProductAuditService;
import com.campus.market.module.product.image.ProductImageService;
import com.campus.market.common.auth.SessionManager;

/** 商品审核入口：/audit/** 由认证拦截器强制管理员角色，审核权限归属管理员。 */
@Controller
public class ProductAuditController {
    private final ProductAuditService audits;
    private final ProductImageService images;
    private final SessionManager sessions;

    public ProductAuditController(ProductAuditService audits,ProductImageService images,SessionManager sessions) {
        this.audits=audits;this.images=images;this.sessions=sessions;
    }

    @GetMapping("/audit/list")
    public String list(@RequestParam(required = false) String status,
                       @RequestParam(required = false) Integer page, Model model) {
        AuditStatus filter = parseStatus(status);
        model.addAttribute("pageTitle", "商品审核");
        model.addAttribute("activeNav", "audit");
        model.addAttribute("page", audits.list(filter, PageRequest.of(page, null)));
        model.addAttribute("statuses", AuditStatus.values());
        model.addAttribute("selectedStatus", filter == null ? "" : filter.name());
        return "audit/product-list";
    }

    /** 管理员专用商品详情：公开详情页会过滤待审商品返回 404，审核员需要检查描述与图片。 */
    @GetMapping("/audit/{id}")
    public String detail(@PathVariable long id, @RequestParam(defaultValue = "false") boolean fromReport,
                         Model model, HttpServletRequest request) {
        model.addAttribute("pageTitle", fromReport ? "举报商品详情" : "审核详情");
        model.addAttribute("activeNav", fromReport ? "admin-report" : "audit");
        model.addAttribute("fromReport", fromReport);
        var product=audits.detail(id);
        model.addAttribute("product", product);
        model.addAttribute("gallery",images.viewerGallery(sessions.require(request),id,product.sellerId()));
        return "audit/product-detail";
    }

    @PostMapping("/audit/{id}/approve")
    public String approve(@PathVariable long id, @RequestParam(required = false) String note,
                          HttpServletRequest request, RedirectAttributes redirect) {
        audits.decide(id, true, currentUserId(request), note);
        redirect.addFlashAttribute("successMessage", "商品已通过审核，现在对访客可见。");
        return "redirect:/audit/list";
    }

    @PostMapping("/audit/{id}/reject")
    public String reject(@PathVariable long id, @RequestParam(required = false) String note,
                         HttpServletRequest request, RedirectAttributes redirect) {
        audits.decide(id, false, currentUserId(request), note);
        redirect.addFlashAttribute("successMessage", "商品已驳回，访客将看不到它，卖家可修改后重新提交。");
        return "redirect:/audit/list?status=PENDING";
    }

    @PostMapping("/audit/{id}/block")
    public String block(@PathVariable long id, @RequestParam(required = false) String reason,
                        HttpServletRequest request, RedirectAttributes redirect) {
        audits.forceOff(id, currentUserId(request), reason);
        redirect.addFlashAttribute("successMessage", "商品已强制下架并屏蔽；未完成订单已关闭并写入操作日志。");
        return "redirect:/audit/list";
    }

    private long currentUserId(HttpServletRequest request) {
        Object current = request.getAttribute("currentUser");
        if (current instanceof SessionUser user) { return user.id(); }
        throw new BusinessException(ErrorCode.LOGIN_REQUIRED);
    }

    private static AuditStatus parseStatus(String status) {
        if (status == null || status.isBlank()) { return AuditStatus.PENDING; }
        try { return AuditStatus.valueOf(status.strip()); } catch (IllegalArgumentException ignored) { return AuditStatus.PENDING; }
    }
}

