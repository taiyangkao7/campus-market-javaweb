package com.campus.market.module.catalog.controller;
import jakarta.validation.Valid;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import com.campus.market.common.api.ApiResponse;
import com.campus.market.common.auth.PublicEndpoint;
import com.campus.market.common.page.PageResult;
import com.campus.market.module.catalog.dto.*;
import com.campus.market.module.catalog.service.PublicProductService;
import com.campus.market.common.auth.SessionManager;
import com.campus.market.module.favorite.service.FavoriteService;
import jakarta.servlet.http.HttpServletRequest;
import com.campus.market.module.trade.service.PurchaseEntryService;
import com.campus.market.module.product.image.ProductImageService;
import com.campus.market.module.trade.service.ReviewService;
import jakarta.servlet.http.HttpServletResponse;
import com.campus.market.module.message.service.ProductMessageService;
import com.campus.market.module.report.repository.ProductReportRepository;

@Controller
@PublicEndpoint
public class PublicProductController {
    private final PublicProductService products;
    private final ProductPageModel pages;
    private final FavoriteService favorites;
    private final SessionManager sessions;
    private final PurchaseEntryService purchases;
    private final ProductImageService images;
    private final ReviewService reviews;
    private final ProductReportRepository reports;
    private final ProductMessageService messages;

    public PublicProductController(PublicProductService products, ProductPageModel pages,FavoriteService favorites,SessionManager sessions,PurchaseEntryService purchases,ProductImageService images,
            ReviewService reviews, ProductReportRepository reports, ProductMessageService messages) {
        this.products=products; this.pages=pages; this.favorites=favorites; this.sessions=sessions; this.purchases=purchases; this.images=images;this.reviews=reviews;
        this.reports = reports;
        this.messages = messages;
    }
    @GetMapping("/product/list")
    public String list(@Valid @ModelAttribute("search") ProductSearch search, Model model) { return pages.render(search, model, false); }
    @GetMapping("/product/detail/{id}")
    public String detail(@PathVariable long id, Model model,HttpServletRequest request,HttpServletResponse response) {
        var product = products.detail(id);
        model.addAttribute("pageTitle", product.title()); model.addAttribute("activeNav", "products");
        model.addAttribute("product", product);
        var gallery=images.publicGallery(id);
        model.addAttribute("gallery",gallery.isEmpty()?java.util.List.of(product.imageUrl()):gallery);
        model.addAttribute("favorited",favorites.contains(sessions.current(request),id));
        model.addAttribute("purchase",purchases.state(sessions.current(request),id));
        model.addAttribute("sellerReview",reviews.publicOverview(products.visibleSellerId(id)).orElse(null));
        response.setHeader("Cache-Control","no-store");
        // 被举报商品打红标：待处理或已处理属实的举报都算；驳回（DISMISSED）自动撤标。
        model.addAttribute("reportBadge", reports.openCategory(id)
                .map(code -> switch (code) {
                    case "OBSCENE" -> "淫秽物品";
                    case "QUALITY" -> "伪劣物品";
                    default -> "危险商品";
                }).orElse(null));
        model.addAttribute("messages", messages.list(id));
        return "product/detail";
    }
    @ResponseBody @GetMapping("/api/public/products/{id}/images")
    public ApiResponse<java.util.List<String>> gallery(@PathVariable long id) {
        products.detail(id);
        return ApiResponse.success(images.publicGallery(id));
    }
    @ResponseBody @GetMapping("/api/public/products")
    public ApiResponse<PageResult<PublicProduct>> api(@Valid @ModelAttribute ProductSearch search) { return ApiResponse.success(products.search(search)); }
    @ResponseBody @GetMapping("/api/public/products/{id}")
    public ApiResponse<PublicProduct> apiDetail(@PathVariable long id) { return ApiResponse.success(products.detail(id)); }
}
