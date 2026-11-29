package com.campus.trade.notify;

/**
 * 通知通道异常（NOTIFY_FAIL，见接口约定 §9.1 错误码表）。
 *
 * <p>该异常<b>不返回给主业务流程</b>：投递发生在业务事务提交之后，
 * 失败只会让 outbox 事件进入待补发队列（RETRYING → DEAD），交易数据不受影响。</p>
 */
public class NotificationChannelException extends RuntimeException
{
    public NotificationChannelException(String message)
    {
        super(message);
    }
}
