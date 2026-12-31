package com.campus.market.module.trade.controller;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.auth.SessionManager;
import com.campus.market.common.exception.BusinessException;
import com.campus.market.module.trade.service.PurchaseEntryService;

/** A owns the HTML entry; B owns order persistence, APIs and transaction logic. */
@Controller
public class PurchaseEntryController {
    private final SessionManager sessions;
    private final PurchaseEntryService purchases;
    public PurchaseEntryController(SessionManager sessions, PurchaseEntryService purchases) {
        this.sessions=sessions; this.purchases=purchases;
    }

    @PostMapping(value="/product/{id}/purchase",consumes=MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    public String create(@PathVariable long id, HttpServletRequest request, RedirectAttributes redirect) {
        // No client buyer/seller/price/return URL; even a duplicated CSRF field is rejected.
        if(request.getParameterMap().entrySet().stream().anyMatch(entry ->
                !entry.getKey().equals("_csrf") || entry.getValue().length!=1)) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT);
        }
        long orderId=purchases.create(sessions.require(request),id);
        redirect.addFlashAttribute("successMessage","购买申请已提交，订单编号 "+orderId+"，请等待卖家确认");
        return "redirect:/user/orders";
    }
}
