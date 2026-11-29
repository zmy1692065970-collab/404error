package com.campus.trade.notify;

/**
 * 一条待投递的通知事件草稿。由事件采集方（业务状态变更事务或状态扫描补偿）构造，
 * 交给 {@link OutboxWriter} 去重落库，再由 {@link OutboxRelayJob} 投递成站内信。
 *
 * @param dedupeKey      去重键（全表唯一），格式约定为 {@code 事件类型:业务对象id:接收人id}
 * @param eventType      事件类型 = 站内信模板编码
 * @param transitionCode V2.5 状态转换编号（可空）
 * @param aggregateType  业务对象类型（ORDER/ITEM/...）
 * @param aggregateId    业务对象 id
 * @param recipientId    接收人 user id
 * @param title          站内信标题（服务端生成）
 * @param content        站内信正文（已做隐私裁剪）
 * @param payload        事件负载摘要（排查用，不含隐私字段）
 */
public record NotificationDraft(String dedupeKey, String eventType, String transitionCode, String aggregateType,
                                String aggregateId, String recipientId, String title, String content, String payload)
{
    /** 统一去重键构造：事件类型 + 业务对象 + 接收人（+ 状态指纹） */
    public static String key(String eventType, String aggregateId, String recipientId, String fingerprint)
    {
        String base = eventType + ":" + aggregateId + ":" + recipientId;
        return fingerprint == null || fingerprint.isBlank() ? base : base + ":" + fingerprint;
    }

    /** 该类是否为“通知事件”事件源（用于示例与测试构造） */
    public NotificationDraft withContent(String newTitle, String newContent)
    {
        return new NotificationDraft(dedupeKey, eventType, transitionCode, aggregateType, aggregateId, recipientId, newTitle, newContent, payload);
    }
}
