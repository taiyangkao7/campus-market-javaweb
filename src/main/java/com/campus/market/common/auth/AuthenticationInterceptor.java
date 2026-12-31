package com.campus.market.common.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.exception.BusinessException;
import com.campus.market.common.status.Role;
import com.campus.market.common.web.RequestType;
import com.campus.market.module.user.repository.UserIdentityRepository;

@Component
public class AuthenticationInterceptor implements HandlerInterceptor {
    private final SessionManager sessions;
    private final UserIdentityRepository users;

    public AuthenticationInterceptor(SessionManager sessions, UserIdentityRepository users) {
        this.sessions = sessions;
        this.users = users;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        if (!(handler instanceof HandlerMethod method)) { return true; }
        String path = request.getRequestURI().substring(request.getContextPath().length());
        boolean statisticsRead = "GET".equalsIgnoreCase(request.getMethod())
                && (path.equals("/admin/statistics") || path.equals("/admin/statistics/chart-data"));
        boolean admin = !statisticsRead && (path.equals("/admin") || path.startsWith("/admin/")
                || path.equals("/api/admin") || path.startsWith("/api/admin/")
                || path.equals("/audit") || path.startsWith("/audit/")
                || annotated(method, AdminRequired.class));
        boolean publicAccess = statisticsRead || (!admin && annotated(method, PublicEndpoint.class));
        SessionUser user = sessions.current(request);
        if (user != null) {
            SessionUser stored = users.findEnabled(user.id()).orElse(null);
            user = stored != null && stored.credentialVersion() == user.credentialVersion() ? stored : null;
            if (user == null) { sessions.invalidate(request); }
            else { request.getSession().setAttribute(SessionKeys.CURRENT_USER, user); }
        }
        request.setAttribute("currentUser", user);
        if (publicAccess) { return true; }
        if (user == null) {
            if (RequestType.isApi(request)) { throw new BusinessException(ErrorCode.LOGIN_REQUIRED); }
            response.sendRedirect(request.getContextPath() + "/login?required=true");
            return false;
        }
        if (admin && user.role() != Role.ADMIN) { throw new BusinessException(ErrorCode.FORBIDDEN); }
        return true;
    }

    private boolean annotated(HandlerMethod method, Class<? extends java.lang.annotation.Annotation> annotation) {
        return AnnotatedElementUtils.hasAnnotation(method.getMethod(), annotation)
                || AnnotatedElementUtils.hasAnnotation(method.getBeanType(), annotation);
    }
}
