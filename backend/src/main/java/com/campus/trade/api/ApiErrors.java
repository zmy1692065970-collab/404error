package com.campus.trade.api;

import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import java.util.*;

/**
 * 全局异常映射：把服务层抛出的异常翻译成统一的 HTTP 状态 + {code,message} 响应，
 * 避免每个 Controller 重复写 try/catch。
 */
@RestControllerAdvice
public class ApiErrors
{
    /** 参数校验或业务规则不满足：HTTP 400，code=1 */
    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<ApiResponse<Void>> bad(IllegalArgumentException e)
    {
        return ResponseEntity.badRequest().body(new ApiResponse<>(1, e.getMessage(), null));
    }

    /** 越权操作（如审核自己的商品、非卖家确认订单）：HTTP 403，code=2 */
    @ExceptionHandler(SecurityException.class)
    ResponseEntity<ApiResponse<Void>> forbidden(SecurityException e)
    {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(new ApiResponse<>(2, e.getMessage(), null));
    }

    /** 记录不存在（orElseThrow 抛出）：HTTP 404，code=3 */
    @ExceptionHandler(NoSuchElementException.class)
    ResponseEntity<ApiResponse<Void>> missing(NoSuchElementException e)
    {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new ApiResponse<>(3, "not found", null));
    }
}