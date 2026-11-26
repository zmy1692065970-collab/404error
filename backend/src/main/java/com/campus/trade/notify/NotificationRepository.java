package com.campus.trade.notify;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Optional;

/** 站内信数据访问（S5）：本人视角分页、未读计数、已读标记、消费者幂等检查。 */
public interface NotificationRepository extends JpaRepository<Notification, String>
{
    /** 消费者幂等：同一事件 + 接收人 + 模板只允许一条站内信（AT-10 消息重复处理） */
    boolean existsByEventIdAndRecipientIdAndTemplateCode(String eventId, String recipientId, String templateCode);

    /** 本人全部通知，按时间倒序分页 */
    Page<Notification> findByRecipientIdOrderByCreatedAtDesc(String recipientId, Pageable page);

    /** 本人未读通知，按时间倒序分页 */
    Page<Notification> findByRecipientIdAndReadFlagFalseOrderByCreatedAtDesc(String recipientId, Pageable page);

    /** 未读数（FR-11-03） */
    long countByRecipientIdAndReadFlagFalse(String recipientId);

    /** 本人通知总数 */
    long countByRecipientId(String recipientId);

    /** 只允许操作本人的通知：越权 id 直接查不到（ADR-09 对象级鉴权） */
    Optional<Notification> findByIdAndRecipientId(String id, String recipientId);

    /** 本人未读全部已读（FR-11-03），返回受影响行数 */
    @Modifying(clearAutomatically = true)
    @Query("update Notification n set n.readFlag=true, n.readAt=:now where n.recipientId=:recipientId and n.readFlag=false")
    int markAllRead(@Param("recipientId") String recipientId, @Param("now") LocalDateTime now);
}
