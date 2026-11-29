package com.campus.trade.repo;

import com.campus.trade.domain.HandoverRecord;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.*;

public interface HandoverRepository extends JpaRepository<HandoverRecord, String> {
    Optional<HandoverRecord> findByOrderId(String orderId);

    List<HandoverRecord> findByOrderIdIn(Collection<String> orderIds);
}
