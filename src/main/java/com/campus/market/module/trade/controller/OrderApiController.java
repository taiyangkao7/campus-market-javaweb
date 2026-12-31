package com.campus.market.module.trade.controller;

import java.util.*;
import jakarta.servlet.http.*;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import com.campus.market.common.api.*;
import com.campus.market.common.auth.SessionManager;
import com.campus.market.common.exception.BusinessException;
import com.campus.market.common.page.PageResult;
import com.campus.market.common.status.OrderStatus;
import com.campus.market.module.trade.dto.OrderForms;
import com.campus.market.module.trade.repository.OrderRepository;
import com.campus.market.module.trade.service.*;

@RestController
public class OrderApiController {
    private final SessionManager sessions;
    private final TradeStateService states;
    private final OrderQueryService queries;
    private final OrderContactService contacts;
    private final ReviewService reviews;
    public OrderApiController(SessionManager sessions,TradeStateService states,OrderQueryService queries,
            OrderContactService contacts,ReviewService reviews) {
        this.sessions=sessions;this.states=states;this.queries=queries;this.contacts=contacts;this.reviews=reviews;
    }
    @ModelAttribute void noStore(HttpServletResponse response) {response.setHeader("Cache-Control","no-store");}
    static void fields(HttpServletRequest request,String... allowed) {
        var names=Set.of(allowed);
        if(request.getParameterMap().entrySet().stream().anyMatch(e->!names.contains(e.getKey()) || e.getValue().length!=1))
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT);
    }
    private static void empty(Map<String,Object> body,HttpServletRequest request) {
        fields(request,"_csrf");
        if(body!=null && !body.isEmpty()) throw new BusinessException(ErrorCode.INVALID_ARGUMENT);
    }
    @PostMapping(value="/api/orders/create",consumes=MediaType.APPLICATION_JSON_VALUE)
    public ApiResponse<TradeStateService.State> create(@Valid @RequestBody OrderForms.Create form,HttpServletRequest request) {
        fields(request,"_csrf");
        return ApiResponse.success(states.createOrder(sessions.require(request),form.productId()));
    }
    @PostMapping("/api/orders/{id}/{action:accept|complete}")
    public ApiResponse<TradeStateService.State> action(@PathVariable long id,@PathVariable String action,
            @RequestBody(required=false) Map<String,Object> body,HttpServletRequest request) {
        empty(body,request);var actor=sessions.require(request);
        return ApiResponse.success(action.equals("accept")?states.acceptOrder(actor,id):states.completeOrder(actor,id));
    }
    @PostMapping(value="/api/orders/{id}/{action:reject|cancel}",consumes=MediaType.APPLICATION_JSON_VALUE)
    public ApiResponse<TradeStateService.State> reason(@PathVariable long id,@PathVariable String action,
            @Valid @RequestBody OrderForms.Reason form,HttpServletRequest request) {
        fields(request,"_csrf");var actor=sessions.require(request);
        return ApiResponse.success(action.equals("reject")?states.rejectOrder(actor,id,form.reason()):states.cancelOrder(actor,id,form.reason()));
    }
    @PostMapping(value="/api/orders/{id}/changes",consumes=MediaType.APPLICATION_JSON_VALUE)
    public ApiResponse<TradeStateService.ChangeState> change(@PathVariable long id,
            @Valid @RequestBody OrderForms.Change form,HttpServletRequest request) {
        fields(request,"_csrf");
        var actor=sessions.require(request);
        if("APPOINTMENT".equals(form.kind()))
            return ApiResponse.success(states.requestAppointment(actor,id,form.proposedAreaId(),form.proposedBuilding(),form.proposedTime(),form.reason()));
        if(form.proposedAreaId()!=null || form.proposedBuilding()!=null || form.proposedTime()!=null) throw new BusinessException(ErrorCode.INVALID_ARGUMENT);
        return ApiResponse.success(states.requestCancellation(actor,id,form.kind(),form.reason()));
    }
    @PostMapping("/api/order-changes/{id}/{action:accept|reject}")
    public ApiResponse<TradeStateService.ChangeState> respond(@PathVariable long id,@PathVariable String action,
            @RequestBody(required=false) Map<String,Object> body,HttpServletRequest request) {
        empty(body,request);
        return ApiResponse.success(states.respondChange(sessions.require(request),id,action.equals("accept")));
    }
    @GetMapping("/api/user/orders")
    public ApiResponse<PageResult<OrderRepository.OwnOrder>> mine(@RequestParam(required=false) Integer page,
            @RequestParam(required=false) OrderStatus status,HttpServletRequest request) {
        fields(request,"page","status");
        return ApiResponse.success(queries.mine(sessions.require(request),page,status));
    }
    @GetMapping("/api/orders/{id}")
    public ApiResponse<OrderRepository.Detail> detail(@PathVariable long id,HttpServletRequest request) {
        fields(request);
        return ApiResponse.success(queries.detail(sessions.require(request),id));
    }
    @GetMapping("/api/orders/{id}/contact")
    public ApiResponse<OrderContactService.Contact> contact(@PathVariable long id,HttpServletRequest request) {
        fields(request);
        return ApiResponse.success(contacts.get(sessions.require(request),id));
    }
    @PostMapping(value="/api/orders/{id}/review",consumes=MediaType.APPLICATION_JSON_VALUE)
    public ApiResponse<ReviewService.Created> review(@PathVariable long id,@Valid @RequestBody OrderForms.Review form,HttpServletRequest request) {
        fields(request,"_csrf");
        return ApiResponse.success(reviews.create(sessions.require(request),id,form.score(),form.content()));
    }
    @GetMapping("/api/user/reviews")
    public ApiResponse<?> reviews(@RequestParam(required=false) Integer page,HttpServletRequest request) {
        fields(request,"page");return ApiResponse.success(reviews.mine(sessions.require(request),page));
    }
}
