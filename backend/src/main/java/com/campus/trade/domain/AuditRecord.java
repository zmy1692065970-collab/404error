package com.campus.trade.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.util.UUID;
import lombok.*;

@Entity
@Table(name = "audit_record")
@Getter
@Setter
@NoArgsConstructor
public class AuditRecord {

    @Id
    private String id = UUID.randomUUID().toString();

    private String itemId;
    private String auditorId;
    private boolean approved;
    private String rejectReason;
    @com.fasterxml.jackson.annotation.JsonIgnore
    @Column(columnDefinition = "text") private String rejectedSnapshot;
    private LocalDateTime createdAt = LocalDateTime.now();
}
