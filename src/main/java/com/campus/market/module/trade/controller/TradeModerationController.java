package com.campus.market.module.trade.controller;

import jakarta.servlet.http.*;
import jakarta.validation.Valid;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import com.campus.market.common.api.*;
import com.campus.market.common.auth.*;
import com.campus.market.common.exception.BusinessException;
import com.campus.market.module.trade.dto.OrderForms;
import com.campus.market.module.trade.repository.TradeModerationRepository;
import com.campus.market.module.trade.service.*;
import com.campus.market.module.catalog.dto.PageNavigation;
import org.springframework.web.util.UriComponentsBuilder;

/** B事务的可运行管理入口；C可复用API或直接调用服务。 */
@Controller
public class TradeModerationController {
    private final SessionManager sessions;private final ActorAccess access;
    private final TradeStateService states;private final TradeModerationRepository rows;private final ReviewService reviews;
    private final TradeModerationQueryService queries;
    public TradeModerationController(SessionManager sessions,ActorAccess access,TradeStateService states,TradeModerationRepository rows,ReviewService reviews,TradeModerationQueryService queries) {
        this.sessions=sessions;this.access=access;this.states=states;this.rows=rows;this.reviews=reviews;this.queries=queries;
    }
    @ModelAttribute void noStore(HttpServletResponse response) {response.setHeader("Cache-Control","no-store");}
    @GetMapping("/admin/trade/products")
    public String products(@RequestParam(defaultValue="all") String tradeStatus,@RequestParam(defaultValue="all") String auditStatus,
            @RequestParam(required=false) Long productId,@RequestParam(required=false) String keyword,
            @RequestParam(required=false) Integer page,HttpServletRequest request,Model model) {
        OrderApiController.fields(request,"tradeStatus","auditStatus","productId","keyword","page");
        var result=queries.products(sessions.require(request),tradeStatus,auditStatus,productId,keyword,page);
        var filters=result.filters();
        model.addAttribute("result",result.products());model.addAttribute("filters",filters);
        model.addAttribute("tradeStates",com.campus.market.common.status.ProductTradeStatus.values());
        model.addAttribute("auditStates",com.campus.market.common.status.AuditStatus.values());
        model.addAttribute("navigation",PageNavigation.of(result.products(),n->{
            var url=UriComponentsBuilder.fromPath("/admin/trade/products").queryParam("tradeStatus",filters.tradeStatus())
                .queryParam("auditStatus",filters.auditStatus()).queryParam("page",n);
            if(filters.productId()!=null) url.queryParam("productId",filters.productId());
            if(!filters.keyword().isEmpty()) url.queryParam("keyword",filters.keyword());
            return url.build().encode().toUriString();
        }));
        model.addAttribute("pageTitle","交易处置");model.addAttribute("activeNav","admin-trades");return "trade-admin/products";
    }
    @GetMapping("/api/admin/trade/products") @ResponseBody
    public ApiResponse<?> productsApi(@RequestParam(defaultValue="all") String tradeStatus,@RequestParam(defaultValue="all") String auditStatus,
            @RequestParam(required=false) Long productId,@RequestParam(required=false) String keyword,
            @RequestParam(required=false) Integer page,HttpServletRequest request) {
        OrderApiController.fields(request,"tradeStatus","auditStatus","productId","keyword","page");
        return ApiResponse.success(queries.products(sessions.require(request),tradeStatus,auditStatus,productId,keyword,page).products());
    }
    @GetMapping("/admin/trade/reviews")
    public String reviews(@RequestParam(defaultValue="all") String visibility,@RequestParam(required=false) Long orderId,
            @RequestParam(required=false) Integer page,HttpServletRequest request,Model model) {
        OrderApiController.fields(request,"page","visibility","orderId");
        var result=reviews.administration(sessions.require(request),visibility,orderId,page);
        model.addAttribute("result",result);model.addAttribute("visibility",visibility);model.addAttribute("orderId",orderId);
        model.addAttribute("navigation",PageNavigation.of(result,n->{
            var url=UriComponentsBuilder.fromPath("/admin/trade/reviews").queryParam("visibility",visibility).queryParam("page",n);
            if(orderId!=null) url.queryParam("orderId",orderId);return url.build().toUriString();
        }));
        model.addAttribute("pageTitle","评价管理");model.addAttribute("activeNav","admin-reviews");return "trade-admin/reviews";
    }
    @GetMapping("/api/admin/trade/reviews") @ResponseBody
    public ApiResponse<?> reviewsApi(@RequestParam(defaultValue="all") String visibility,@RequestParam(required=false) Long orderId,
            @RequestParam(required=false) Integer page,HttpServletRequest request) {
        OrderApiController.fields(request,"page","visibility","orderId");
        return ApiResponse.success(reviews.administration(sessions.require(request),visibility,orderId,page));
    }
    @PostMapping(value="/api/admin/products/{id}/force-off-shelf",consumes="application/json") @ResponseBody
    public ApiResponse<?> block(@PathVariable long id,@Valid @RequestBody OrderForms.Reason form,HttpServletRequest request) {
        OrderApiController.fields(request,"_csrf");
        return ApiResponse.success(states.forceOffShelf(sessions.require(request),id,form.reason()));
    }
    @GetMapping("/admin/trade/products/{id}")
    public String product(@PathVariable long id,HttpServletRequest request,Model model) {
        OrderApiController.fields(request);access.admin(sessions.require(request));
        if(id<=0) throw new BusinessException(ErrorCode.INVALID_ARGUMENT);
        model.addAttribute("product",rows.product(id).orElseThrow(()->new BusinessException(ErrorCode.NOT_FOUND)));
        model.addAttribute("history",rows.history(id));model.addAttribute("pageTitle","交易管理处置");model.addAttribute("activeNav","admin-trades");
        return "trade-admin/product";
    }
    @PostMapping(value="/admin/trade/products/{id}/force-off-shelf",consumes="application/x-www-form-urlencoded")
    public String productPost(@PathVariable long id,HttpServletRequest request,RedirectAttributes redirect) {
        OrderApiController.fields(request,"_csrf","reason");
        states.forceOffShelf(sessions.require(request),id,request.getParameter("reason"));
        redirect.addFlashAttribute("successMessage","商品已屏蔽，未完成订单已管理关闭；已成交历史保留");
        return "redirect:/admin/trade/products/"+id;
    }
    @PostMapping(value="/api/admin/reviews/{id}/hide",consumes="application/json") @ResponseBody
    public ApiResponse<?> hide(@PathVariable long id,@Valid @RequestBody OrderForms.Reason form,HttpServletRequest request) {
        OrderApiController.fields(request,"_csrf");return ApiResponse.success(reviews.hide(sessions.require(request),id,form.reason()));
    }
    @GetMapping("/api/admin/reviews/{id}") @ResponseBody
    public ApiResponse<?> evidence(@PathVariable long id,HttpServletRequest request) {
        OrderApiController.fields(request);return ApiResponse.success(reviews.evidence(sessions.require(request),id));
    }
    @GetMapping("/admin/trade/reviews/{id}")
    public String review(@PathVariable long id,HttpServletRequest request,Model model) {
        OrderApiController.fields(request);
        model.addAttribute("review",reviews.evidence(sessions.require(request),id));
        model.addAttribute("pageTitle","评价管理处置");model.addAttribute("activeNav","admin-reviews");return "trade-admin/review";
    }
    @PostMapping(value="/admin/trade/reviews/{id}/hide",consumes="application/x-www-form-urlencoded")
    public String hidePost(@PathVariable long id,HttpServletRequest request,RedirectAttributes redirect) {
        OrderApiController.fields(request,"_csrf","reason");reviews.hide(sessions.require(request),id,request.getParameter("reason"));
        redirect.addFlashAttribute("successMessage","评价已屏蔽，原文与管理记录已保留");
        return "redirect:/admin/trade/reviews/"+id;
    }
}
