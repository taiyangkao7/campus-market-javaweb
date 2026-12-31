package com.campus.market.common.auth;

import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 40)
public class AccountContextFilter extends OncePerRequestFilter {
    private static final Pattern ACCOUNT_PATH = Pattern.compile("^/w/([a-f0-9]{32})(/.*)?$");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String base = request.getContextPath();
        String path = request.getRequestURI().substring(base.length());
        request.setAttribute("multiAccountLoginUrl", base + "/login");
        var match = ACCOUNT_PATH.matcher(path);
        try {
            if (match.matches()) {
                String prefix = "/w/" + match.group(1);
                String route = match.group(2) == null ? "/" : match.group(2);
                chain.doFilter(new AccountRequest(request, match.group(1), prefix, route), response);
            } else if (path.equals("/w") || path.startsWith("/w/")) {
                response.sendError(404);
            } else if (navigation(request, path)) {
                // Each visit to an unscoped page opens a fresh account context.
                // The context key alone never authenticates a request.
                request.getSession(true);
                String target = base + "/w/" + UUID.randomUUID().toString().replace("-", "") + path;
                if (request.getQueryString() != null) { target += "?" + request.getQueryString(); }
                response.setHeader("Cache-Control", "no-store");
                response.sendRedirect(target);
            } else {
                chain.doFilter(request, response);
            }
        } catch (AccountRequest.AccountLimitException limit) {
            response.setStatus(429);
            response.setContentType("text/plain;charset=UTF-8");
            response.getWriter().write("同时登录的账号页面过多，请退出暂时不用的账号后重试。");
        }
    }

    private boolean navigation(HttpServletRequest request, String path) {
        if (!"GET".equals(request.getMethod()) || path.startsWith("/api/") || path.startsWith("/internal/")
                || path.startsWith("/css/") || path.startsWith("/js/") || path.startsWith("/images/")
                || path.equals("/favicon.ico") || path.equals("/error")) { return false; }
        String accept = request.getHeader("Accept");
        return "document".equals(request.getHeader("Sec-Fetch-Dest")) || accept != null && accept.contains("text/html");
    }
}
