package com.campus.market.module.portal.controller;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import com.campus.market.common.auth.PublicEndpoint;
import com.campus.market.common.auth.SessionUser;
import com.campus.market.module.catalog.controller.ProductPageModel;
import com.campus.market.module.catalog.dto.ProductSearch;

@Controller
@PublicEndpoint
public class PortalController {
    private final ProductPageModel pages;

    public PortalController(ProductPageModel pages) { this.pages = pages; }

    @GetMapping("/")
    public String home(@Valid @ModelAttribute("search") ProductSearch search, Model model,
                       @RequestAttribute(name = "currentUser", required = false) SessionUser actor) {
        return pages.render(search, model, true, actor);
    }

}
