package com.campus.market.module.favorite.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import com.campus.market.common.api.ApiResponse;
import com.campus.market.common.auth.SessionManager;
import com.campus.market.common.page.PageResult;
import com.campus.market.module.catalog.dto.PageNavigation;
import com.campus.market.module.favorite.dto.*;
import com.campus.market.module.favorite.service.FavoriteService;

@Controller
public class FavoriteController {
    private final SessionManager sessions;
    private final FavoriteService favorites;
    public FavoriteController(SessionManager sessions,FavoriteService favorites) { this.sessions=sessions; this.favorites=favorites; }
    @GetMapping("/user/favorites")
    public String mine(@RequestParam(required=false) Integer page,HttpServletRequest request,Model model) {
        var result=favorites.mine(sessions.require(request),page);
        model.addAttribute("pageTitle","我的收藏"); model.addAttribute("activeNav","center");
        model.addAttribute("result",result);
        model.addAttribute("navigation",PageNavigation.of(result,n -> "/user/favorites?page="+n));
        return "favorite/list";
    }
    @ResponseBody @GetMapping("/api/user/favorites")
    public ApiResponse<PageResult<OwnFavorite>> apiMine(@RequestParam(required=false) Integer page,HttpServletRequest request) {
        return ApiResponse.success(favorites.mine(sessions.require(request),page));
    }
    @ResponseBody @PostMapping(value="/api/favorites/add",consumes=MediaType.APPLICATION_JSON_VALUE)
    public ApiResponse<FavoriteService.State> add(@Valid @RequestBody FavoriteInput input,HttpServletRequest request) {
        return ApiResponse.success(favorites.add(sessions.require(request),input.productId()));
    }
    @ResponseBody @PostMapping(value="/api/favorites/remove",consumes=MediaType.APPLICATION_JSON_VALUE)
    public ApiResponse<FavoriteService.State> remove(@Valid @RequestBody FavoriteInput input,HttpServletRequest request) {
        return ApiResponse.success(favorites.remove(sessions.require(request),input.productId()));
    }
    @PostMapping("/favorites/{id}/add")
    public String addForm(@PathVariable long id,HttpServletRequest request,RedirectAttributes redirect) {
        favorites.add(sessions.require(request),id); redirect.addFlashAttribute("successMessage","已加入收藏");
        return "redirect:/product/detail/"+id;
    }
    @PostMapping("/favorites/{id}/remove")
    public String removeForm(@PathVariable long id,@RequestParam(defaultValue="false") boolean fromList,
                            @RequestParam(required=false) Integer page,HttpServletRequest request,RedirectAttributes redirect) {
        com.campus.market.common.page.PageRequest.of(page,null);
        favorites.remove(sessions.require(request),id); redirect.addFlashAttribute("successMessage","已取消收藏");
        return fromList ? "redirect:/user/favorites?page="+(page == null ? 1 : page) : "redirect:/product/detail/"+id;
    }
}
