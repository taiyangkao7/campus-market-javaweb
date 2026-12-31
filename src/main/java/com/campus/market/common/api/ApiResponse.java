package com.campus.market.common.api;

public record ApiResponse<T>(int code, String message, T data) {
    public static <T> ApiResponse<T> success(T data) {
        return new ApiResponse<>(0, "成功", data);
    }

    public static ApiResponse<Object> failure(ErrorCode error, Object data) {
        return new ApiResponse<>(error.code(), error.message(), data);
    }
}
