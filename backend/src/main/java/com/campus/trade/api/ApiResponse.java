package com.campus.trade.api;

/** 接口的统一返回格式。code 为 0 表示成功，无返回数据的操作允许 data 为空。 */
public record ApiResponse<T>(int code, String message, T data) {
    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(0, "ok", data);
    }

    public static ApiResponse<Void> ok() {
        return ok(null);
    }
}
