package com.campus.market.common.web;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.servlet.mvc.method.annotation.ExtendedServletRequestDataBinder;
import org.springframework.web.servlet.ModelAndView;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.web.ErrorResponder;
import com.campus.market.common.web.RequestType;
import org.springframework.web.servlet.HandlerMapping;

public final class FormSupport {
    private FormSupport() {}

    public static void allow(WebDataBinder binder, String... fields) {
        binder.setAllowedFields(fields);
        // Spring MVC 6.2 也会绑定请求头；账号表单只接受明确列出的表单字段。
        if (binder instanceof ExtendedServletRequestDataBinder servletBinder) {
            servletBinder.setHeaderPredicate(name -> false);
        }
    }

    public static Map<String, String> fields(BindingResult result) {
        return fields(result,null);
    }

    public static Map<String, String> fields(BindingResult result,HttpServletRequest request) {
        Map<String, String> fields = new LinkedHashMap<>();
        result.getFieldErrors().forEach(error -> fields.putIfAbsent(
                error.getField().equals("passwordsMatch") ? "confirmPassword" : error.getField(), error.getDefaultMessage()));
        result.getGlobalErrors().forEach(error -> fields.putIfAbsent("form", error.getDefaultMessage()));
        // MVC includes URI variables in binding. Ignore only server-supplied path keys,
        // never a same-named client form/query parameter.
        Object variables=request==null ? null : request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
        for(String field:result.getSuppressedFields()) {
            boolean routeOnly=variables instanceof Map<?,?> routes && routes.containsKey(field)
                    && !request.getParameterMap().containsKey(field);
            if(!routeOnly) fields.put("form","提交了不允许修改的字段，请刷新页面后重试");
        }
        return fields;
    }

    public static ModelAndView invalid(String view, String title, Map<String, String> fields, ErrorCode code,
                               Model model, ErrorResponder errors, HttpServletRequest request,
                               HttpServletResponse response) throws IOException {
        if (RequestType.isApi(request)) { return errors.render(request, response, code, fields); }
        response.setStatus(code.status().value());
        model.addAttribute("pageTitle", title);
        model.addAttribute("fieldErrors", fields);
        return new ModelAndView(view, model.asMap());
    }
}
