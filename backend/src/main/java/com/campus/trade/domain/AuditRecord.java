package com.campus.trade.domain;

import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * 商品审核留痕：每次审核通过/驳回都写一条，便于追溯“谁在什么时候以什么理由审的”。
 */
@Entity
@Table(name = "audit_record")
@Getter
@Setter
@NoArgsConstructor
public class AuditRecord
{
    @Id
    private String id = UUID.randomUUID().toString();
    /** 被审核的商品 id */
    private String itemId;
    /** 审核人用户 id（ADMIN 或 AUDITOR） */
    private String auditorId;
    /** 审核结论：true=通过，false=驳回 */
    private boolean approved;
    /** 驳回理由，通过时为空 */
    private String rejectReason;
    private LocalDateTime createdAt = LocalDateTime.now();
}