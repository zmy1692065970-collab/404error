package com.campus.trade.repo;

import com.campus.trade.domain.HandoverRecord;
import java.util.*;
import org.springframework.data.jpa.repository.JpaRepository;

public interface HandoverRepository extends JpaRepository<HandoverRecord, String> {
    Optional<HandoverRecord> findByOrderId(String orderId);
}
