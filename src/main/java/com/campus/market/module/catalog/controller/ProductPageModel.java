package com.campus.market.module.catalog.controller;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.springframework.ui.Model;
import com.campus.market.module.catalog.dto.*;
import com.campus.market.module.catalog.service.*;
import com.campus.market.module.announcement.service.PublicAnnouncementService;
import com.campus.market.module.report.repository.ProductReportRepository;

@Component
public class ProductPageModel {
    private final PublicProductService products;
    private final DictionaryService dictionaries;
    private final PublicAnnouncementService announcements;
    private final ProductReportRepository reports;

    public ProductPageModel(PublicProductService products, DictionaryService dictionaries,
            PublicAnnouncementService announcements, ProductReportRepository reports) {
        this.products = products; this.dictionaries = dictionaries;
        this.announcements = announcements; this.reports = reports;
    }

    public String render(ProductSearch search, Model model, boolean home) {
        var result = products.search(search);
        String path = home ? "/" : "/product/list";
        model.addAttribute("pageTitle", home ? "首页" : ("popular".equals(search.sort()) ? "热门商品" : "逛商品"));
        model.addAttribute("activeNav", home ? "home" : "products");
        model.addAttribute("homePage", home); model.addAttribute("listPath", path);
        model.addAttribute("search", search); model.addAttribute("result", result);
        model.addAttribute("navigation", PageNavigation.of(result, page -> search.url(path, page)));
        model.addAttribute("dictionaries", dictionaries.available());
        model.addAttribute("recentAnnouncements", announcements.recent());
        model.addAttribute("popupAnnouncement", announcements.latest());
        // 列表卡片右上角举报角标：被举报商品直接可见（危险/淫秽/伪劣）。
        List<Long> ids = result.items().stream().map(PublicProduct::id).toList();
        Map<Long, String> tags = new HashMap<>();
        reports.openCategories(ids).forEach((id, code) -> tags.put(id, switch (code) {
            case "OBSCENE" -> "淫秽";
            case "QUALITY" -> "伪劣";
            default -> "危险";
        }));
        model.addAttribute("reportTags", tags);
        return "home";
    }
}
