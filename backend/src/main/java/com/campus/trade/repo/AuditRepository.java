package com.campus.trade.repo;

import com.campus.trade.domain.AuditRecord;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AuditRepository extends JpaRepository<AuditRecord, String> {}
