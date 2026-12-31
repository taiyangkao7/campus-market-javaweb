package com.campus.market.module.catalog.controller;
import org.springframework.stereotype.Component;
import org.springframework.ui.Model;
import com.campus.market.common.auth.SessionUser;
import com.campus.market.module.catalog.dto.*;
import com.campus.market.module.catalog.service.*;
import com.campus.market.module.announcement.service.PublicAnnouncementService;

@Component
public class ProductPageModel {
    private final PublicProductService products;
    private final DictionaryService dictionaries;
    private final PublicAnnouncementService announcements;

    public ProductPageModel(PublicProductService products, DictionaryService dictionaries,
            PublicAnnouncementService announcements) {
        this.products = products; this.dictionaries = dictionaries;
        this.announcements = announcements;
    }

    public String render(ProductSearch search, Model model, boolean home, SessionUser actor) {
        var result = products.search(search);
        String path = home ? "/" : "/product/list";
        model.addAttribute("pageTitle", home ? "首页" : ("popular".equals(search.sort()) ? "热门商品" : "逛商品"));
        model.addAttribute("activeNav", home ? "home" : "products");
        model.addAttribute("homePage", home); model.addAttribute("listPath", path);
        model.addAttribute("search", search); model.addAttribute("result", result);
        model.addAttribute("navigation", PageNavigation.of(result, page -> search.url(path, page)));
        model.addAttribute("dictionaries", dictionaries.available());
        model.addAttribute("recentAnnouncements", announcements.recent());
        model.addAttribute("popupAnnouncement", announcements.popup(actor));
        return "home";
    }
}
