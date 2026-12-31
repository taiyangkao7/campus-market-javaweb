package com.campus.market.common.web;

import java.io.IOException;
import java.util.Arrays;
import java.util.Map;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.web.servlet.error.ErrorController;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;
import com.campus.market.common.api.ErrorCode;

@Controller
public class ApplicationErrorController implements ErrorController {
    private final ErrorResponder errors;

    public ApplicationErrorController(ErrorResponder errors) { this.errors = errors; }

    @RequestMapping("/error")
    public ModelAndView error(HttpServletRequest request, HttpServletResponse response) throws IOException {
        Object status = request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE);
        Object specified = request.getAttribute(ErrorResponder.ERROR_ATTRIBUTE);
        ErrorCode error = specified instanceof ErrorCode code ? code
                : Arrays.stream(ErrorCode.values()).filter(code -> Integer.valueOf(code.status().value()).equals(status))
                    .findFirst().orElse(ErrorCode.SYSTEM_ERROR);
        return errors.render(request, response, error, Map.of());
    }
}
