package com.campus.market.module.trade.integration;
import org.springframework.stereotype.Component;
import org.springframework.ui.Model;
import com.campus.market.common.auth.SessionUser;
import com.campus.market.common.page.PageRequest;
import com.campus.market.module.catalog.dto.PageNavigation;
import com.campus.market.module.trade.service.OrderQueryService;
import com.campus.market.module.user.dto.MemberSection;
import com.campus.market.module.user.integration.MemberActivityPage;
@Component
public class OwnOrdersPage implements MemberActivityPage {
    private final OrderQueryService orders;
    public OwnOrdersPage(OrderQueryService orders) {this.orders=orders;}
    @Override public MemberSection section() {return MemberSection.ORDERS;}
    @Override public String render(SessionUser actor,PageRequest page,Model model) {
        var result=orders.mine(actor,page.page(),null);
        model.addAttribute("result",result);
        model.addAttribute("navigation",PageNavigation.of(result,n->"/user/orders?page="+n));
        return "order/mine";
    }
}
