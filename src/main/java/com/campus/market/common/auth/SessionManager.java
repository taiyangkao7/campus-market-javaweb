package com.campus.market.common.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Component;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.exception.BusinessException;

@Component
public class SessionManager {
    private final HttpSessionCsrfTokenRepository csrfTokens;

    public SessionManager(HttpSessionCsrfTokenRepository csrfTokens) { this.csrfTokens = csrfTokens; }

    public SessionUser current(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        return session != null && session.getAttribute(SessionKeys.CURRENT_USER) instanceof SessionUser user
                ? user : null;
    }

    public SessionUser require(HttpServletRequest request) {
        SessionUser user = current(request);
        if (user == null) { throw new BusinessException(ErrorCode.LOGIN_REQUIRED); }
        return user;
    }

    /** 仅由认证 Service 在校验数据库账号状态和 BCrypt 密码后调用。 */
    public void establish(HttpServletRequest request, SessionUser verifiedUser) {
        HttpSession session = request.getSession(true);
        Object monitor = session instanceof AccountSession account ? account.authenticationMonitor() : session;
        synchronized (monitor) {
            request.changeSessionId();
            // Only this account's CSRF token is rotated; other tabs retain theirs.
            csrfTokens.saveToken(null, request, null);
            request.getSession().setAttribute(SessionKeys.CURRENT_USER, verifiedUser);
        }
    }

    public void invalidate(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session != null) { session.invalidate(); }
    }
}
