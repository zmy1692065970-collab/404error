package com.campus.trade.notify;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

/** 通知事件发件箱数据访问（S5）。 */
public interface OutboxEventRepository extends JpaRepository<OutboxEvent, String>
{
    /** 去重检查：同一业务事实是否已经采集成事件 */
    boolean existsByDedupeKey(String dedupeKey);

    /** 取到期待投递的事件：状态属于给定集合且 nextAttemptAt 已到，按创建时间先后处理 */
    List<OutboxEvent> findByStatusInAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(Collection<OutboxStatus> statuses, LocalDateTime at, Pageable page);

    /** 按状态统计积压（监控用：待补发积压、待人工处理数） */
    long countByStatus(OutboxStatus status);

    /** 管理端补发队列列表 */
    List<OutboxEvent> findByStatusOrderByCreatedAtDesc(OutboxStatus status, Pageable page);

    /** 管理端总览：最近的事件 */
    List<OutboxEvent> findAllByOrderByCreatedAtDesc(Pageable page);

    /** 某业务对象产生的全部事件（排查“这条订单通知了谁”） */
    List<OutboxEvent> findByAggregateTypeAndAggregateIdOrderByCreatedAtAsc(String aggregateType, String aggregateId);
}
