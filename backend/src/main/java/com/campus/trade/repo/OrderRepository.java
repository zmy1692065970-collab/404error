package com.campus.trade.repo;

import com.campus.trade.domain.OrderStatus;
import com.campus.trade.domain.OrderTicket;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface OrderRepository extends JpaRepository<OrderTicket, String> {
    boolean existsByItemIdAndStatusIn(String itemId, List<OrderStatus> statuses);

    List<OrderTicket> findByBuyerIdOrSellerIdOrderByCreatedAtDesc(String buyer, String seller);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from OrderTicket o where o.id=:id")
    Optional<OrderTicket> lockOrder(@Param("id") String id);

    @Query(
            "select o.id from OrderTicket o where o.status=:status and o.createdAt < :deadline"
                + " order by o.id")
    List<String> expiredIds(
            @Param("status") OrderStatus status, @Param("deadline") LocalDateTime deadline);
}
