package com.campus.market.module.trade.controller;

import jakarta.servlet.http.*;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import com.campus.market.common.auth.PublicEndpoint;
import com.campus.market.module.catalog.dto.PageNavigation;
import com.campus.market.module.trade.service.ReviewService;

@Controller
public class SellerReviewPageController {
    private final ReviewService reviews;
    public SellerReviewPageController(ReviewService reviews) {this.reviews=reviews;}
    @PublicEndpoint @GetMapping("/seller/{id}/reviews")
    public String list(@PathVariable long id,@RequestParam(required=false) Integer page,
            HttpServletRequest request,HttpServletResponse response,Model model) {
        response.setHeader("Cache-Control","no-store");OrderApiController.fields(request,"page");
        var result=reviews.sellerPage(id,page);
        model.addAttribute("seller",result.seller());model.addAttribute("result",result.reviews());
        model.addAttribute("navigation",PageNavigation.of(result.reviews(),n->"/seller/"+id+"/reviews?page="+n));
        model.addAttribute("pageTitle","卖家评价");model.addAttribute("activeNav","products");return "review/seller";
    }
}
