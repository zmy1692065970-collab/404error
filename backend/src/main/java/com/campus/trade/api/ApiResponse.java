package com.campus.trade.api;

/**
 * 统一响应信封：所有接口都返回 { code, message, data }。
 * code=0 表示成功，非 0 表示业务失败（1=参数/业务错误，2=越权，3=资源不存在，见 ApiErrors）。
 * 前端 client.js 就是靠 code 判断成败的。
 */
public record ApiResponse<T>(int code, String message, T data)
{
    /** 成功响应，携带业务数据 */
    public static <T> ApiResponse<T> ok(T data)
    {
        return new ApiResponse<>(0, "ok", data);
    }

    /** 成功响应，无数据体（如收藏/取消收藏） */
    public static ApiResponse<Void> ok()
    {
        return ok(null);
    }
}