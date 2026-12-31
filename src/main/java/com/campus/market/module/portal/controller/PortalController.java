package com.campus.market.module.portal.controller;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.GetMapping;
import com.campus.market.common.auth.PublicEndpoint;
import com.campus.market.module.catalog.controller.ProductPageModel;
import com.campus.market.module.catalog.dto.ProductSearch;

@Controller
@PublicEndpoint
public class PortalController {
    private final ProductPageModel pages;

    public PortalController(ProductPageModel pages) { this.pages = pages; }

    @GetMapping("/")
    public String home(@Valid @ModelAttribute("search") ProductSearch search, Model model) { return pages.render(search, model, true); }

}
