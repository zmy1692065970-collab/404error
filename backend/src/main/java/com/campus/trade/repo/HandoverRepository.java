package com.campus.trade.repo;

import com.campus.trade.domain.HandoverRecord;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.*;

/** 交付凭证数据访问。 */
public interface HandoverRepository extends JpaRepository<HandoverRecord, String>
{
    /** 按订单查交付凭证（一单一凭证） */
    Optional<HandoverRecord> findByOrderId(String orderId);
}