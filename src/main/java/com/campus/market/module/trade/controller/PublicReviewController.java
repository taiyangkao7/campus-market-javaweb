package com.campus.market.module.trade.controller;

import org.springframework.web.bind.annotation.*;
import jakarta.servlet.http.HttpServletRequest;
import com.campus.market.common.api.ApiResponse;
import com.campus.market.common.auth.PublicEndpoint;
import com.campus.market.module.trade.service.ReviewService;

@RestController
public class PublicReviewController {
    private final ReviewService reviews;
    public PublicReviewController(ReviewService reviews) {this.reviews=reviews;}
    @ModelAttribute void noStore(jakarta.servlet.http.HttpServletResponse response) {response.setHeader("Cache-Control","no-store");}
    @PublicEndpoint @GetMapping("/api/public/sellers/{id}/reviews")
    public ApiResponse<?> list(@PathVariable long id,@RequestParam(required=false) Integer page,HttpServletRequest request) {
        OrderApiController.fields(request,"page");return ApiResponse.success(reviews.publicForSeller(id,page));
    }
}
