package com.campus.market.module.user.controller;

import java.io.IOException;
import java.util.Map;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import com.campus.market.common.api.ApiResponse;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.auth.SessionKeys;
import com.campus.market.common.auth.SessionManager;
import com.campus.market.common.auth.SessionUser;
import com.campus.market.common.web.ErrorResponder;
import com.campus.market.common.web.FormSupport;
import com.campus.market.module.user.dto.MemberSection;
import com.campus.market.module.user.dto.OwnProfile;
import com.campus.market.module.user.dto.ProfileForm;
import com.campus.market.module.user.service.OwnProfileService;
import com.campus.market.module.user.service.MemberActivityService;
import com.campus.market.common.page.PageRequest;

@Controller
public class MemberController {
    private final SessionManager sessions;
    private final OwnProfileService profiles;
    private final ErrorResponder errors;
    private final MemberActivityService activities;

    public MemberController(SessionManager sessions, OwnProfileService profiles, ErrorResponder errors, MemberActivityService activities) {
        this.sessions = sessions; this.profiles = profiles; this.errors = errors; this.activities=activities;
    }

    @InitBinder("profileForm")
    void profileFields(WebDataBinder binder) { FormSupport.allow(binder, "nickname", "contact", "_csrf"); }

    @GetMapping("/user/center")
    public String center(HttpServletRequest request, Model model) {
        model.addAttribute("pageTitle", "个人中心");
        model.addAttribute("activeNav", "center");
        model.addAttribute("profile", profiles.view(sessions.require(request)));
        model.addAttribute("memberSections", MemberSection.values());
        model.addAttribute("memberAvailability", activities.availability());
        return "user/center";
    }

    @GetMapping("/user/profile")
    public String profile(HttpServletRequest request, Model model) {
        OwnProfile profile = profiles.view(sessions.require(request));
        ProfileForm form = new ProfileForm();
        form.setNickname(profile.nickname()); form.setContact(profile.contact());
        profileModel(model, profile);
        model.addAttribute("profileForm", form);
        return "user/profile";
    }

    @PostMapping(value = "/user/profile", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    public ModelAndView update(@Valid @ModelAttribute("profileForm") ProfileForm form, BindingResult binding,
                               Model model, HttpServletRequest request, HttpServletResponse response,
                               RedirectAttributes redirect) throws IOException {
        SessionUser actor = sessions.require(request);
        Map<String, String> fields = FormSupport.fields(binding);
        if (!fields.isEmpty()) {
            profileModel(model, profiles.view(actor));
            return FormSupport.invalid("user/profile", "个人资料", fields, ErrorCode.INVALID_ARGUMENT, model, errors, request, response);
        }
        OwnProfile updated = profiles.update(actor, form);
        request.getSession().setAttribute(SessionKeys.CURRENT_USER, new SessionUser(actor.id(), updated.nickname(), actor.role(),actor.credentialVersion()));
        redirect.addFlashAttribute("successMessage", "个人资料已保存");
        return new ModelAndView("redirect:/user/profile");
    }

    @GetMapping({"/user/products", "/user/orders", "/user/reviews"})
    public String activity(@RequestParam(required=false) Integer page, HttpServletRequest request, Model model) {
        if(request.getParameterMap().entrySet().stream().anyMatch(entry ->
                !entry.getKey().equals("page") || entry.getValue().length!=1)) {
            throw new com.campus.market.common.exception.BusinessException(ErrorCode.INVALID_ARGUMENT);
        }
        MemberSection section = MemberSection.fromPath(request.getRequestURI().substring(request.getContextPath().length()));
        return activities.render(section,sessions.require(request),PageRequest.of(page,null),model);
    }

    @GetMapping("/api/session")
    @ResponseBody
    public ApiResponse<SessionUser> session(HttpServletRequest request) {
        return ApiResponse.success(sessions.require(request));
    }

    @GetMapping("/api/user/profile")
    @ResponseBody
    public ApiResponse<OwnProfile> ownProfile(HttpServletRequest request) {
        return ApiResponse.success(profiles.view(sessions.require(request)));
    }

    private void profileModel(Model model, OwnProfile profile) {
        model.addAttribute("pageTitle", "个人资料");
        model.addAttribute("activeNav", "center");
        model.addAttribute("profile", profile);
    }
}
