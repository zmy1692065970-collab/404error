package com.campus.trade.repo;

import com.campus.trade.domain.AuditRecord;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Optional;

public interface AuditRepository extends JpaRepository<AuditRecord, String> {
    Optional<AuditRecord> findFirstByItemIdOrderByCreatedAtDescIdDesc(String itemId);
    @Query(
            "select max(a.createdAt) from AuditRecord a where a.itemId = :id and a.approved = true")
    Optional<LocalDateTime> lastApproval(@Param("id") String id);
}
