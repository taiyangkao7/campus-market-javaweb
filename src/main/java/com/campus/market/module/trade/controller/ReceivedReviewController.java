package com.campus.market.module.trade.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import com.campus.market.common.api.ApiResponse;
import com.campus.market.common.auth.SessionManager;
import com.campus.market.module.catalog.dto.PageNavigation;
import com.campus.market.module.trade.service.ReviewService;

/** 卖家本人收到的评价；不开放代查任意用户的参数。 */
@Controller
public class ReceivedReviewController {
    private final SessionManager sessions;
    private final ReviewService reviews;
    public ReceivedReviewController(SessionManager sessions,ReviewService reviews) {this.sessions=sessions;this.reviews=reviews;}
    @ModelAttribute void noStore(HttpServletResponse response) {response.setHeader("Cache-Control","no-store");}
    @GetMapping("/user/reviews/received")
    public String page(@RequestParam(required=false) Integer page,HttpServletRequest request,Model model) {
        OrderApiController.fields(request,"page");
        var actor=sessions.require(request);var result=reviews.received(actor,page);
        model.addAttribute("result",result);model.addAttribute("sellerId",actor.id());
        model.addAttribute("navigation",PageNavigation.of(result,n->"/user/reviews/received?page="+n));
        model.addAttribute("pageTitle","我收到的评价");model.addAttribute("activeNav","center");
        return "review/received";
    }
    @GetMapping("/api/user/reviews/received") @ResponseBody
    public ApiResponse<?> api(@RequestParam(required=false) Integer page,HttpServletRequest request) {
        OrderApiController.fields(request,"page");return ApiResponse.success(reviews.received(sessions.require(request),page));
    }
}
