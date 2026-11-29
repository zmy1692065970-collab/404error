package com.campus.trade.api;

import com.campus.trade.security.PermissionAudit;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MultipartException;

import java.util.NoSuchElementException;

@RestControllerAdvice
public class ApiErrors {
    public record Failure(String code, String message) {}

    private final PermissionAudit audit;

    public ApiErrors(PermissionAudit audit) {
        this.audit = audit;
    }

    private ResponseEntity<Failure> response(BusinessError error) {
        return ResponseEntity.status(error.status)
                .body(new Failure(error.code, error.getMessage()));
    }

    @ExceptionHandler(BusinessError.class)
    ResponseEntity<Failure> business(BusinessError error, HttpServletRequest request) {
        if (error.status == 403) audit.denied(request);
        return response(error);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<Failure> invalidFields(MethodArgumentNotValidException error) {
        var field = error.getBindingResult().getFieldError();
        return response(
                BusinessError.input(field == null ? "请检查填写的资料" : field.getDefaultMessage()));
    }

    @ExceptionHandler({
        HttpMessageNotReadableException.class,
        MethodArgumentTypeMismatchException.class,
        ConstraintViolationException.class,
        org.springframework.web.bind.ServletRequestBindingException.class
    })
    ResponseEntity<Failure> invalidInput() {
        return response(BusinessError.input("请求内容或字段格式不正确"));
    }

    @ExceptionHandler(MultipartException.class)
    ResponseEntity<Failure> upload() {
        return response(BusinessError.invalidUpload("请选择不超过 5 MB 的有效图片"));
    }

    @ExceptionHandler({
        OptimisticLockingFailureException.class,
        DataIntegrityViolationException.class
    })
    ResponseEntity<Failure> conflict() {
        return response(BusinessError.conflict("数据已改变或违反唯一约束，请刷新后重试"));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<Failure> bad(IllegalArgumentException e) {
        return response(BusinessError.rule(e.getMessage()));
    }

    @ExceptionHandler({SecurityException.class, AccessDeniedException.class})
    ResponseEntity<Failure> forbidden(HttpServletRequest request) {
        audit.denied(request);
        return response(BusinessError.forbidden("当前账号没有操作权限"));
    }

    @ExceptionHandler(NoSuchElementException.class)
    ResponseEntity<Failure> missing() {
        return response(BusinessError.missing("记录不存在或不可见"));
    }
}
