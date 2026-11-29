package com.campus.trade.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.util.UUID;
import lombok.*;

/** BR-14：同一处置仅可申诉一次；管理员复核人不得与原处置执行人相同。 */
@Entity
@Table(name = "appeal")
@Getter
@Setter
@NoArgsConstructor
public class Appeal {

    @Id
    private String id = UUID.randomUUID().toString();

    @Column(nullable = false)
    private String reportId;

    @Column(nullable = false, unique = true)
    private String sanctionId;

    @Column(nullable = false)
    private String appellantId;

    @Column(nullable = false, length = 1000)
    private String reason;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private AppealStatus status = AppealStatus.PENDING;

    private String reviewerId;
    private LocalDateTime reviewedAt;

    @Column(length = 1000)
    private String decisionReason;

    private LocalDateTime createdAt = LocalDateTime.now();
}
