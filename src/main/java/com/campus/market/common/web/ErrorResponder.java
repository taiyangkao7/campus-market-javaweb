package com.campus.market.common.web;

import java.io.IOException;
import java.util.Map;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.ModelAndView;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.campus.market.common.api.ApiResponse;
import com.campus.market.common.api.ErrorCode;

@Component
public class ErrorResponder {
    public static final String ERROR_ATTRIBUTE = "campus.errorCode";
    private final ObjectMapper mapper;

    public ErrorResponder(ObjectMapper mapper) { this.mapper = mapper; }

    public ModelAndView render(HttpServletRequest request, HttpServletResponse response,
                               ErrorCode error, Map<String, String> fieldErrors) throws IOException {
        response.setStatus(error.status().value());
        if (RequestType.isApi(request)) {
            response.setContentType("application/json;charset=UTF-8");
            mapper.writeValue(response.getWriter(), ApiResponse.failure(error,
                    fieldErrors.isEmpty() ? null : Map.of("fieldErrors", fieldErrors)));
            return null;
        }
        ModelAndView view = new ModelAndView("error/status");
        view.addObject("pageTitle", "请求未完成");
        view.addObject("status", error.status().value());
        view.addObject("errorMessage", error.message());
        view.addObject("fieldErrors", fieldErrors);
        view.addObject("currentUser", request.getAttribute("currentUser"));
        return view;
    }

    public void send(HttpServletRequest request, HttpServletResponse response, ErrorCode error) throws IOException {
        if (RequestType.isApi(request)) { render(request, response, error, Map.of()); }
        else {
            request.setAttribute(ERROR_ATTRIBUTE, error);
            response.sendError(error.status().value());
        }
    }
}
