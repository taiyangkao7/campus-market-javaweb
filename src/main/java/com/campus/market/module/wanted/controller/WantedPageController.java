package com.campus.market.module.wanted.controller;

import java.io.IOException;
import jakarta.servlet.http.*;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.auth.*;
import com.campus.market.common.exception.BusinessException;
import com.campus.market.common.status.WantedStatus;
import com.campus.market.common.web.*;
import com.campus.market.module.catalog.dto.PageNavigation;
import com.campus.market.module.catalog.service.DictionaryService;
import com.campus.market.module.wanted.dto.*;
import com.campus.market.module.wanted.service.WantedService;

@Controller
public class WantedPageController {
    private final WantedService posts;
    private final SessionManager sessions;
    private final DictionaryService dictionaries;
    private final ErrorResponder errors;
    public WantedPageController(WantedService posts,SessionManager sessions,DictionaryService dictionaries,ErrorResponder errors) {
        this.posts=posts; this.sessions=sessions; this.dictionaries=dictionaries; this.errors=errors;
    }
    @InitBinder("wantedForm")
    void fields(WebDataBinder binder) { FormSupport.allow(binder,"title","categoryId","budget","areaId","description","_csrf"); }
    @PublicEndpoint @GetMapping("/wanted/list")
    public String list(@Valid @ModelAttribute("search") WantedSearch search,Model model) {
        var result=posts.search(search); basic(model,"求购广场","wanted");
        model.addAttribute("dictionaries",dictionaries.available()); model.addAttribute("result",result);
        model.addAttribute("navigation",PageNavigation.of(result,search::url));
        return "wanted/list";
    }
    @PublicEndpoint @GetMapping("/wanted/detail/{id}")
    public String detail(@PathVariable long id,Model model) {
        var post=posts.detail(id); basic(model,post.title(),"wanted"); model.addAttribute("post",post);
        return "wanted/detail";
    }
    @GetMapping("/user/wanted")
    public String mine(@RequestParam(required=false) Integer page,@RequestParam(required=false) WantedStatus status,HttpServletRequest request,Model model) {
        var result=posts.mine(sessions.require(request),page,status); basic(model,"我的求购","center");
        model.addAttribute("result",result); model.addAttribute("selectedStatus",status);
        model.addAttribute("statuses",WantedStatus.values());
        model.addAttribute("navigation",PageNavigation.of(result,n->"/user/wanted?page="+n+(status==null ? "" : "&status="+status.name())));
        return "wanted/mine";
    }
    @GetMapping("/wanted/new")
    public String createPage(HttpServletRequest request,Model model) {
        sessions.require(request); formModel(model,null); model.addAttribute("wantedForm",new WantedForm()); return "wanted/form";
    }
    @GetMapping("/wanted/{id}/edit")
    public String editPage(@PathVariable long id,HttpServletRequest request,Model model) {
        var own=posts.own(sessions.require(request),id);
        if(own.status()!=WantedStatus.OPEN) throw new BusinessException(ErrorCode.STATE_CONFLICT);
        var post=own.post(); var form=new WantedForm(); form.setTitle(post.title()); form.setCategoryId(post.categoryId());
        form.setBudget(post.budget()); form.setAreaId(post.areaId()); form.setDescription(post.description());
        formModel(model,id); model.addAttribute("wantedForm",form); return "wanted/form";
    }
    @PostMapping(value="/wanted/create",consumes=MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    public ModelAndView create(@Valid @ModelAttribute("wantedForm") WantedForm form,BindingResult binding,Model model,
            HttpServletRequest request,HttpServletResponse response,RedirectAttributes redirect) throws IOException {
        return save(null,form,binding,model,request,response,redirect);
    }
    @PostMapping(value="/wanted/{id}/update",consumes=MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    public ModelAndView update(@PathVariable long id,@Valid @ModelAttribute("wantedForm") WantedForm form,BindingResult binding,Model model,
            HttpServletRequest request,HttpServletResponse response,RedirectAttributes redirect) throws IOException {
        return save(id,form,binding,model,request,response,redirect);
    }
    private ModelAndView save(Long id,WantedForm form,BindingResult binding,Model model,HttpServletRequest request,
            HttpServletResponse response,RedirectAttributes redirect) throws IOException {
        var actor=sessions.require(request);
        // Check ownership even when the submitted form is invalid.
        if(id!=null) posts.own(actor,id);
        var fields=FormSupport.fields(binding,request);
        if(fields.isEmpty()) {
            try {
                if(id==null) posts.create(actor,form); else posts.update(actor,id,form);
                redirect.addFlashAttribute("successMessage",id==null ? "求购已发布" : "求购已更新");
                return new ModelAndView("redirect:/user/wanted");
            } catch(BusinessException exception) {
                if(exception.error()!=ErrorCode.INVALID_ARGUMENT) throw exception;
                fields.put("form","所选分类或校园区域已停用，请重新选择");
            }
        }
        formModel(model,id);
        return FormSupport.invalid("wanted/form",id==null ? "发布求购" : "编辑求购",fields,ErrorCode.INVALID_ARGUMENT,model,errors,request,response);
    }
    @PostMapping("/wanted/{id}/resolve")
    public String resolve(@PathVariable long id,HttpServletRequest request,RedirectAttributes redirect) {
        posts.resolve(sessions.require(request),id); redirect.addFlashAttribute("successMessage","已标记为解决"); return "redirect:/user/wanted";
    }
    @PostMapping("/wanted/{id}/close")
    public String close(@PathVariable long id,HttpServletRequest request,RedirectAttributes redirect) {
        posts.close(sessions.require(request),id); redirect.addFlashAttribute("successMessage","求购已关闭"); return "redirect:/user/wanted";
    }
    private void formModel(Model model,Long id) {
        basic(model,id==null ? "发布求购" : "编辑求购","center"); model.addAttribute("wantedId",id);
        model.addAttribute("dictionaries",dictionaries.available());
    }
    private static void basic(Model model,String title,String nav) { model.addAttribute("pageTitle",title); model.addAttribute("activeNav",nav); }
}
