package com.campus.market.module.product.integration;

import org.springframework.stereotype.Component;
import org.springframework.ui.Model;
import com.campus.market.common.auth.SessionUser;
import com.campus.market.common.page.PageRequest;
import com.campus.market.module.catalog.dto.PageNavigation;
import com.campus.market.module.product.service.ProductService;
import com.campus.market.module.user.dto.MemberSection;
import com.campus.market.module.user.integration.MemberActivityPage;

/** Connects B2's real product list to the existing personal-center boundary. */
@Component
public class OwnProductsPage implements MemberActivityPage {
    private final ProductService products;

    public OwnProductsPage(ProductService products) { this.products = products; }

    @Override
    public MemberSection section() { return MemberSection.PRODUCTS; }

    @Override
    public String render(SessionUser actor, PageRequest page, Model model) {
        var result = products.mine(actor, page.page());
        model.addAttribute("result", result);
        model.addAttribute("navigation", PageNavigation.of(result, n -> "/user/products?page=" + n));
        return "product/mine";
    }
}
