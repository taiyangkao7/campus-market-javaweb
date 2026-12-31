package com.campus.market.common.web;

import jakarta.servlet.http.HttpServletRequest;

public final class RequestType {
    private RequestType() { }

    public static boolean isApi(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        String accept = request.getHeader("Accept");
        return path.equals("/api") || path.startsWith("/api/")
                || "XMLHttpRequest".equals(request.getHeader("X-Requested-With"))
                || (accept != null && accept.contains("application/json") && !accept.contains("text/html"));
    }
}
