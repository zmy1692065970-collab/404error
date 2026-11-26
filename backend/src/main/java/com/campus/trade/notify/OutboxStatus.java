package com.campus.trade.notify;

/**
 * 通知事件（outbox）的投递状态，对应架构 ADR-07「通知异步化：outbox + 指数退避」。
 *
 * <pre>
 * PENDING    待投递：业务事务已提交、事件已落库，等待投递任务处理
 * DELIVERED  已投递：站内信已写入 notification 表
 * RETRYING   待补发：本次投递失败，按 1 / 5 / 30 分钟退避后重试（最多 3 次）
 * DEAD       待人工处理：重试次数用尽，须由管理员手动补发（P1 告警项）
 * </pre>
 *
 * 说明：站内信是唯一实际开通的通道（Q-08：微信服务号、短信不开通），
 * DEAD 只表示本次投递失败且自动补发已用尽，不影响已提交的交易数据。
 */
public enum OutboxStatus
{
    PENDING, DELIVERED, RETRYING, DEAD
}
