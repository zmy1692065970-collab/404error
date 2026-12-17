package com.campus.trade.api;

/** 可直接呈现给用户的业务错误。消息中不得包含令牌、个人资料或存储服务的凭据。 */
public class BusinessError extends RuntimeException {
    public final String code;
    public final int status;

    protected BusinessError(int status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public static BusinessError auth(String msg) {
        return new BusinessError(401, "AUTH_FAIL", msg);
    }

    public static BusinessError external(String msg) {
        return new BusinessError(503, "AUTH_UNAVAILABLE", msg);
    }

    public static BusinessError forbidden(String msg) {
        return new BusinessError(403, "PERM_DENIED", msg);
    }

    public static BusinessError conflict(String msg) {
        return new BusinessError(409, "STATE_CONFLICT", msg);
    }

    public static BusinessError rule(String msg) {
        return new BusinessError(400, "RULE_VIOLATION", msg);
    }

    public static BusinessError input(String msg) {
        return rule(msg);
    }

    public static BusinessError missing(String msg) {
        return new BusinessError(404, "RULE_VIOLATION", msg);
    }

    public static BusinessError invalidUpload(String msg) {
        return new BusinessError(400, "UPLOAD_FAIL", msg);
    }

    public static BusinessError upload(String msg) {
        return new BusinessError(502, "UPLOAD_FAIL", msg);
    }
}
