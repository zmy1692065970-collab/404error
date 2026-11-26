package com.campus.trade.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.util.UUID;
import lombok.*;

@Entity
@Table(name = "report_ticket")
@Getter
@Setter
@NoArgsConstructor
public class ReportTicket {

    @Id
    private String id = UUID.randomUUID().toString();

    private String reporterId;
    private String reportedUserId;
    private String reportedItemId;
    private String reportType;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String description;

    @Enumerated(EnumType.STRING)
    private ReportStatus status = ReportStatus.PENDING;

    private String reviewerId;
    private LocalDateTime reviewedAt;
    private LocalDateTime createdAt = LocalDateTime.now();
}
