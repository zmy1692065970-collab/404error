package com.campus.trade.identity;

/** IF-01 仅传递一次性票据，不把票据保存到申请表、日志或队列。 */
public interface CampusIdentityAdapter {
    enum Result {
        APPROVED,
        INVALID,
        UNAVAILABLE
    }

    record Claims(String studentId, String realName, String college) {}

    Result check(String ticket, Claims expected);

    String source();
}
