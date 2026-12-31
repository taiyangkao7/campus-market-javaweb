package com.campus.market.module.message.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import com.campus.market.common.auth.SessionManager;
import com.campus.market.module.message.service.ProductMessageService;
import jakarta.servlet.http.HttpServletRequest;

/** 商品留言的发表入口；留言列表在商品详情页渲染。 */
@Controller
public class ProductMessageController {
    private final ProductMessageService messages;
    private final SessionManager sessions;

    public ProductMessageController(ProductMessageService messages, SessionManager sessions) {
        this.messages = messages;
        this.sessions = sessions;
    }

    @PostMapping("/product/{id}/message")
    public String post(@PathVariable long id, @RequestParam(required = false) String content,
                       HttpServletRequest request, RedirectAttributes redirect) {
        try {
            messages.post(sessions.require(request), id, content);
            redirect.addFlashAttribute("successMessage", "留言已发布。");
        } catch (com.campus.market.common.exception.BusinessException exception) {
            redirect.addFlashAttribute("errorMessage", "留言内容需为 1–300 字。");
        }
        return "redirect:/product/detail/" + id;
    }
}
