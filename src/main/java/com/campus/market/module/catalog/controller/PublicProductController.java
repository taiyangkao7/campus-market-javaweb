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
import com.campus.market.common.auth.SessionUser;
import com.campus.market.module.favorite.service.FavoriteService;
import jakarta.servlet.http.HttpServletRequest;
import com.campus.market.module.trade.service.PurchaseEntryService;
import com.campus.market.module.product.image.ProductImageService;
import com.campus.market.module.trade.service.ReviewService;
import jakarta.servlet.http.HttpServletResponse;
import com.campus.market.module.message.service.ProductMessageService;
import com.campus.market.module.user.service.OwnProfileService;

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
    private final ProductMessageService messages;
    private final OwnProfileService profiles;

    public PublicProductController(PublicProductService products, ProductPageModel pages,FavoriteService favorites,SessionManager sessions,PurchaseEntryService purchases,ProductImageService images,
            ReviewService reviews, ProductMessageService messages, OwnProfileService profiles) {
        this.products=products; this.pages=pages; this.favorites=favorites; this.sessions=sessions; this.purchases=purchases; this.images=images;this.reviews=reviews;
        this.messages = messages;
        this.profiles = profiles;
    }
    @GetMapping("/product/list")
    public String list(@Valid @ModelAttribute("search") ProductSearch search, Model model,
                       @RequestAttribute(name = "currentUser", required = false) SessionUser actor) {
        return pages.render(search, model, false, actor);
    }
    @GetMapping("/product/detail/{id}")
    public String detail(@PathVariable long id, Model model,HttpServletRequest request,HttpServletResponse response) {
        var product = products.detail(id);
        model.addAttribute("pageTitle", product.title()); model.addAttribute("activeNav", "products");
        model.addAttribute("product", product);
        var gallery=images.publicGallery(id);
        model.addAttribute("gallery",gallery.isEmpty()?java.util.List.of(product.imageUrl()):gallery);
        var actor=sessions.current(request);
        var purchase=purchases.state(actor,id);
        model.addAttribute("favorited",favorites.contains(actor,id));
        model.addAttribute("purchase",purchase);
        model.addAttribute("showContactReminder",actor!=null && purchase.available() && !purchase.ownProduct() && profiles.needsContact(actor));
        model.addAttribute("sellerReview",reviews.publicOverview(products.visibleSellerId(id)).orElse(null));
        response.setHeader("Cache-Control","no-store");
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
