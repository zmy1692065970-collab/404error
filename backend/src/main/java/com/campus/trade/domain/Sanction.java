package com.campus.trade.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.util.UUID;
import lombok.*;

/** 处置记录：类型、依据条目、执行人、时间与期限。保留 3 年，不因改判删除。 */
@Entity
@Table(name = "sanction")
@Getter
@Setter
@NoArgsConstructor
public class Sanction {

    @Id
    private String id = UUID.randomUUID().toString();

    @Column(nullable = false)
    private String reportId;

    @Column(nullable = false)
    private String targetUserId;

    private String targetItemId;

    @Column(nullable = false)
    private int level;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private SanctionType type;

    /** 处罚依据条目（BR/FR 编号），执行处置时强制填写。 */
    @Column(nullable = false, length = 500)
    private String basisItems;

    @Column(length = 1000)
    private String reason;

    @Column(nullable = false)
    private String executorId;

    private LocalDateTime executedAt = LocalDateTime.now();
    private LocalDateTime startsAt;
    private LocalDateTime endsAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private SanctionStatus status = SanctionStatus.ACTIVE;

    @Version private long version;
}
