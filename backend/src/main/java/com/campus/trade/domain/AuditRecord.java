package com.campus.trade.domain;
import jakarta.persistence.*; import lombok.*; import java.time.LocalDateTime; import java.util.UUID;
@Entity @Table(name="audit_record") @Getter @Setter @NoArgsConstructor
public class AuditRecord { @Id private String id=UUID.randomUUID().toString(); private String itemId; private String auditorId; private boolean approved; private String rejectReason; private LocalDateTime createdAt=LocalDateTime.now(); }
