package com.campus.market.module.trade.controller;

import jakarta.servlet.http.*;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import com.campus.market.common.auth.SessionManager;
import com.campus.market.module.trade.service.*;
import com.campus.market.module.trade.repository.ReviewRepository;
import com.campus.market.module.catalog.service.DictionaryService;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.exception.BusinessException;
import java.time.*;

@Controller
public class OrderPageController {
    private final SessionManager sessions;
    private final TradeStateService states;
    private final OrderQueryService queries;
    private final OrderContactService contacts;
    private final ReviewService reviews;
    private final ReviewRepository reviewRows;
    private final DictionaryService dictionaries;
    public OrderPageController(SessionManager sessions,TradeStateService states,OrderQueryService queries,
            OrderContactService contacts,ReviewService reviews,ReviewRepository reviewRows,DictionaryService dictionaries) {
        this.sessions=sessions;this.states=states;this.queries=queries;this.contacts=contacts;
        this.reviews=reviews;this.reviewRows=reviewRows;this.dictionaries=dictionaries;
    }
    @ModelAttribute void noStore(HttpServletResponse response) {response.setHeader("Cache-Control","no-store");}
    @GetMapping("/order/{id}")
    public String detail(@PathVariable long id,HttpServletRequest request,Model model) {
        OrderApiController.fields(request);
        var detail=queries.detail(sessions.require(request),id);
        model.addAttribute("detail",detail);
        model.addAttribute("review",detail.review());
        model.addAttribute("areas",dictionaries.available().areas());
        var order=detail.order();
        model.addAttribute("appointmentAreaId",order.meetingAreaId()!=null?order.meetingAreaId():order.productAreaId());
        model.addAttribute("appointmentBuilding",order.meetingTime()!=null?order.meetingBuilding():order.productBuilding());
        model.addAttribute("pageTitle","订单详情");model.addAttribute("activeNav","center");
        return "order/detail";
    }
    @PostMapping(value="/order/{id}/{action:accept|reject|cancel|complete}",consumes=MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    public String act(@PathVariable long id,@PathVariable String action,HttpServletRequest request,RedirectAttributes redirect) {
        boolean needsReason=action.equals("reject") || action.equals("cancel");
        OrderApiController.fields(request,needsReason?new String[]{"_csrf","reason"}:new String[]{"_csrf"});
        var actor=sessions.require(request);
        switch(action) {
            case "accept" -> states.acceptOrder(actor,id);
            case "reject" -> states.rejectOrder(actor,id,request.getParameter("reason"));
            case "cancel" -> states.cancelOrder(actor,id,request.getParameter("reason"));
            case "complete" -> states.completeOrder(actor,id);
            default -> throw new IllegalStateException();
        }
        redirect.addFlashAttribute("successMessage",switch(action) {
            case "accept" -> "已接受购买申请，请双方线下交接";
            case "reject" -> "已拒绝购买申请，商品恢复在售";
            case "cancel" -> "购买申请已取消，商品恢复在售";
            default -> "交易已完成，商品已标记售出";
        });
        return "redirect:/order/"+id;
    }
    @PostMapping(value="/order/{id}/changes",consumes=MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    public String request(@PathVariable long id,HttpServletRequest request,RedirectAttributes redirect) {
        OrderApiController.fields(request,"_csrf","reason");
        states.requestCancellation(sessions.require(request),id,"CANCELLATION",request.getParameter("reason"));
        redirect.addFlashAttribute("successMessage","取消申请已提交，等待另一方确认；商品仍由本订单占用");
        return "redirect:/order/"+id;
    }
    @PostMapping(value="/order-changes/{id}/{action:accept|reject}",consumes=MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    public String respond(@PathVariable long id,@PathVariable String action,HttpServletRequest request,RedirectAttributes redirect) {
        OrderApiController.fields(request,"_csrf");
        var result=states.respondChange(sessions.require(request),id,action.equals("accept"));
        redirect.addFlashAttribute("successMessage",action.equals("accept")?"已同意申请，订单详情已更新":"已拒绝申请，原有订单和预约保持不变");
        return "redirect:/order/"+result.orderId();
    }
    @PostMapping(value="/order/{id}/appointment",consumes=MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    public String appointment(@PathVariable long id,HttpServletRequest request,RedirectAttributes redirect) {
        OrderApiController.fields(request,"_csrf","reason","areaId","building","meetingTime",
                "meetingYear","meetingMonth","meetingDay","meetingClock");
        Long area;Integer building;OffsetDateTime time;
        try {
            area=Long.valueOf(request.getParameter("areaId"));
            building=Integer.valueOf(request.getParameter("building"));
            time=appointmentTime(request).atOffset(ZoneOffset.ofHours(8));
        } catch(NumberFormatException | DateTimeException | NullPointerException failure) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT);
        }
        states.requestAppointment(sessions.require(request),id,area,building,time,request.getParameter("reason"));
        redirect.addFlashAttribute("successMessage","预约申请已提交，对方同意后才生效");
        return "redirect:/order/"+id;
    }
    private static LocalDateTime appointmentTime(HttpServletRequest request) {
        String legacy=request.getParameter("meetingTime");
        String year=request.getParameter("meetingYear");
        String month=request.getParameter("meetingMonth");
        String day=request.getParameter("meetingDay");
        String clock=request.getParameter("meetingClock");
        if (legacy!=null) {
            if (year!=null || month!=null || day!=null || clock!=null) {
                throw new BusinessException(ErrorCode.INVALID_ARGUMENT);
            }
            return LocalDateTime.parse(legacy);
        }
        return LocalDate.of(Integer.parseInt(year),Integer.parseInt(month),Integer.parseInt(day))
                .atTime(LocalTime.parse(clock));
    }
    @GetMapping("/order/{id}/contact")
    public String contact(@PathVariable long id,HttpServletRequest request,Model model) {
        OrderApiController.fields(request);
        model.addAttribute("contact",contacts.get(sessions.require(request),id));
        model.addAttribute("pageTitle","交接联系方式");model.addAttribute("activeNav","center");
        return "order/contact";
    }
    @PostMapping(value="/order/{id}/review",consumes=MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    public String review(@PathVariable long id,HttpServletRequest request,RedirectAttributes redirect) {
        OrderApiController.fields(request,"_csrf","score","content");
        Integer score;
        try {score=Integer.valueOf(request.getParameter("score"));}
        catch(NumberFormatException failure) {throw new BusinessException(ErrorCode.INVALID_ARGUMENT);}
        reviews.create(sessions.require(request),id,score,request.getParameter("content"));
        redirect.addFlashAttribute("successMessage","评价已提交，每笔订单只能评价一次");
        return "redirect:/order/"+id;
    }
}
