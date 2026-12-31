package com.campus.market.module.wanted.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import com.campus.market.common.api.ApiResponse;
import com.campus.market.common.auth.*;
import com.campus.market.common.page.PageResult;
import com.campus.market.common.status.WantedStatus;
import com.campus.market.module.wanted.dto.*;
import com.campus.market.module.wanted.service.WantedService;

@RestController
public class WantedApiController {
    private final WantedService posts;
    private final SessionManager sessions;
    public WantedApiController(WantedService posts,SessionManager sessions) { this.posts=posts; this.sessions=sessions; }
    @PublicEndpoint @GetMapping("/api/public/wanted")
    public ApiResponse<PageResult<PublicWanted>> list(@Valid @ModelAttribute WantedSearch search) { return ApiResponse.success(posts.search(search)); }
    @PublicEndpoint @GetMapping("/api/public/wanted/{id}")
    public ApiResponse<PublicWanted> detail(@PathVariable long id) { return ApiResponse.success(posts.detail(id)); }
    @GetMapping("/api/user/wanted")
    public ApiResponse<PageResult<OwnWanted>> mine(@RequestParam(required=false) Integer page,
            @RequestParam(required=false) WantedStatus status,HttpServletRequest request) {
        return ApiResponse.success(posts.mine(sessions.require(request),page,status));
    }
    @PostMapping(value="/api/wanted/create",consumes=MediaType.APPLICATION_JSON_VALUE)
    public ApiResponse<WantedService.State> create(@Valid @RequestBody WantedForm form,HttpServletRequest request) { return ApiResponse.success(posts.create(sessions.require(request),form)); }
    @PostMapping(value="/api/wanted/{id}/update",consumes=MediaType.APPLICATION_JSON_VALUE)
    public ApiResponse<WantedService.State> update(@PathVariable long id,@Valid @RequestBody WantedForm form,HttpServletRequest request) { return ApiResponse.success(posts.update(sessions.require(request),id,form)); }
    @PostMapping("/api/wanted/{id}/resolve")
    public ApiResponse<WantedService.State> resolve(@PathVariable long id,HttpServletRequest request) { return ApiResponse.success(posts.resolve(sessions.require(request),id)); }
    @PostMapping("/api/wanted/{id}/close")
    public ApiResponse<WantedService.State> close(@PathVariable long id,HttpServletRequest request) { return ApiResponse.success(posts.close(sessions.require(request),id)); }
    @AdminRequired @PostMapping(value="/api/admin/wanted/{id}/close",consumes=MediaType.APPLICATION_JSON_VALUE)
    public ApiResponse<WantedService.AdminClosure> adminClose(@PathVariable long id,@Valid @RequestBody CloseReason reason,HttpServletRequest request) {
        return ApiResponse.success(posts.closeByAdmin(sessions.require(request),id,reason));
    }
}
