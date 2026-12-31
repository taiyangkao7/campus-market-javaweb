package com.campus.market.common.web;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerMapping;
import com.campus.market.common.auth.SessionUser;
import com.campus.market.common.auth.TeamDownloadAccess;

@ControllerAdvice
public class PageModelAdvice {
    private final Environment environment;
    private final TeamDownloadAccess downloads;

    public PageModelAdvice(Environment environment, TeamDownloadAccess downloads) {
        this.environment = environment;
        this.downloads = downloads;
    }

    @ModelAttribute
    public void common(HttpServletRequest request, Model model) {
        Object handler = request.getAttribute(HandlerMapping.BEST_MATCHING_HANDLER_ATTRIBUTE);
        if (handler instanceof HandlerMethod method && (AnnotatedElementUtils.hasAnnotation(method.getMethod(), ResponseBody.class)
                || AnnotatedElementUtils.hasAnnotation(method.getBeanType(), ResponseBody.class))) {
            return; // JSON and gateway authorization responses do not render navigation.
        }
        model.addAttribute("currentUser", request.getAttribute("currentUser"));
        model.addAttribute("multiAccountLoginUrl", request.getAttribute("multiAccountLoginUrl"));
        model.addAttribute("previewMode", environment.acceptsProfiles(Profiles.of("preview")));
        model.addAttribute("teamDownloadsEnabled", environment.getProperty("app.team-downloads.enabled", Boolean.class, false));
        model.addAttribute("canDownloadSource", downloads.allows((SessionUser) request.getAttribute("currentUser")));
    }
}
