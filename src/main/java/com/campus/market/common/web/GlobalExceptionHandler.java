package com.campus.market.common.web;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.validation.BindException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.exception.BusinessException;

@ControllerAdvice
public class GlobalExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);
    private final ErrorResponder errors;

    public GlobalExceptionHandler(ErrorResponder errors) { this.errors = errors; }

    @ExceptionHandler(BusinessException.class)
    public ModelAndView business(BusinessException exception, HttpServletRequest request, HttpServletResponse response) throws IOException {
        return errors.render(request, response, exception.error(), Map.of());
    }

    @ExceptionHandler(BindException.class)
    public ModelAndView validation(BindException exception, HttpServletRequest request, HttpServletResponse response) throws IOException {
        Map<String, String> fields = new LinkedHashMap<>();
        exception.getBindingResult().getFieldErrors().forEach(error -> fields.putIfAbsent(error.getField(), error.getDefaultMessage()));
        return errors.render(request, response, ErrorCode.INVALID_ARGUMENT, fields);
    }

    @ExceptionHandler({MethodArgumentTypeMismatchException.class, ServletRequestBindingException.class,
            HttpMessageNotReadableException.class, ConstraintViolationException.class, HandlerMethodValidationException.class})
    public ModelAndView invalid(Exception exception, HttpServletRequest request, HttpServletResponse response) throws IOException {
        return errors.render(request, response, ErrorCode.INVALID_ARGUMENT, Map.of());
    }

    @ExceptionHandler({NoResourceFoundException.class, NoHandlerFoundException.class})
    public ModelAndView notFound(Exception exception, HttpServletRequest request, HttpServletResponse response) throws IOException {
        return errors.render(request, response, ErrorCode.NOT_FOUND, Map.of());
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ModelAndView method(Exception exception, HttpServletRequest request, HttpServletResponse response) throws IOException {
        return errors.render(request, response, ErrorCode.METHOD_NOT_ALLOWED, Map.of());
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ModelAndView media(Exception exception, HttpServletRequest request, HttpServletResponse response) throws IOException {
        return errors.render(request, response, ErrorCode.UNSUPPORTED_MEDIA_TYPE, Map.of());
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ModelAndView upload(Exception exception, HttpServletRequest request, HttpServletResponse response) throws IOException {
        return errors.render(request, response, ErrorCode.PAYLOAD_TOO_LARGE, Map.of());
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ModelAndView conflict(Exception exception, HttpServletRequest request, HttpServletResponse response) throws IOException {
        return errors.render(request, response, ErrorCode.STATE_CONFLICT, Map.of());
    }

    @ExceptionHandler(DataAccessException.class)
    public ModelAndView database(Exception exception, HttpServletRequest request, HttpServletResponse response) throws IOException {
        // 不记录 SQL 参数、密码或数据库连接信息。
        log.error("Database request failed: {}", exception.getClass().getSimpleName());
        return errors.render(request, response, ErrorCode.DATABASE_UNAVAILABLE, Map.of());
    }

    @ExceptionHandler(Exception.class)
    public ModelAndView unexpected(Exception exception, HttpServletRequest request, HttpServletResponse response) throws IOException {
        log.error("Unhandled request failure: {}", exception.getClass().getSimpleName());
        return errors.render(request, response, ErrorCode.SYSTEM_ERROR, Map.of());
    }
}
