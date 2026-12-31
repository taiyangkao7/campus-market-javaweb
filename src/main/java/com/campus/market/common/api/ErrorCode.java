package com.campus.market.common.api;

import org.springframework.http.HttpStatus;

public enum ErrorCode {
    INVALID_ARGUMENT(40000, HttpStatus.BAD_REQUEST, "请检查填写内容"),
    LOGIN_REQUIRED(40100, HttpStatus.UNAUTHORIZED, "请先登录，或在会话过期后重新登录"),
    INVALID_CREDENTIALS(40101, HttpStatus.UNAUTHORIZED, "账号或密码错误，请重新输入"),
    FORBIDDEN(40300, HttpStatus.FORBIDDEN, "你没有权限执行此操作"),
    INVALID_CSRF(40301, HttpStatus.FORBIDDEN, "页面已过期，请刷新后重试"),
    NOT_FOUND(40400, HttpStatus.NOT_FOUND, "页面或记录不存在"),
    METHOD_NOT_ALLOWED(40500, HttpStatus.METHOD_NOT_ALLOWED, "请求方式不正确"),
    STATE_CONFLICT(40900, HttpStatus.CONFLICT, "当前状态已变化，请刷新后重试"),
    PAYLOAD_TOO_LARGE(41300, HttpStatus.PAYLOAD_TOO_LARGE, "上传文件超过大小限制"),
    UNSUPPORTED_MEDIA_TYPE(41500, HttpStatus.UNSUPPORTED_MEDIA_TYPE, "请求内容格式不受支持"),
    SYSTEM_ERROR(50000, HttpStatus.INTERNAL_SERVER_ERROR, "服务暂时异常，请稍后重试"),
    DATABASE_UNAVAILABLE(50300, HttpStatus.SERVICE_UNAVAILABLE, "服务暂时不可用，请稍后重试"),
    MODULE_UNAVAILABLE(50301, HttpStatus.SERVICE_UNAVAILABLE, "此功能暂未开放，请稍后再试");

    private final int code;
    private final HttpStatus status;
    private final String message;

    ErrorCode(int code, HttpStatus status, String message) {
        this.code = code;
        this.status = status;
        this.message = message;
    }

    public int code() { return code; }
    public HttpStatus status() { return status; }
    public String message() { return message; }
}
