package com.campus.market.module.trade.integration;

import org.springframework.stereotype.Component;
import org.springframework.ui.Model;
import com.campus.market.common.auth.SessionUser;
import com.campus.market.common.page.PageRequest;
import com.campus.market.module.catalog.dto.PageNavigation;
import com.campus.market.module.trade.service.ReviewService;
import com.campus.market.module.user.dto.MemberSection;
import com.campus.market.module.user.integration.MemberActivityPage;

@Component
public class OwnReviewsPage implements MemberActivityPage {
    private final ReviewService reviews;
    public OwnReviewsPage(ReviewService reviews) {this.reviews=reviews;}
    @Override public MemberSection section() {return MemberSection.REVIEWS;}
    @Override public String render(SessionUser actor,PageRequest page,Model model) {
        var result=reviews.mine(actor,page.page());
        model.addAttribute("result",result);
        model.addAttribute("navigation",PageNavigation.of(result,n->"/user/reviews?page="+n));
        return "review/mine";
    }
}
