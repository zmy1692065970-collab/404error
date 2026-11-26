package com.campus.trade.repo;

import com.campus.trade.domain.OrderStatus;
import com.campus.trade.domain.OrderTicket;

import org.springframework.data.jpa.repository.*;

import java.time.LocalDateTime;
import java.util.List;

public interface OrderRepository extends JpaRepository<OrderTicket, String> {
    boolean existsByItemIdAndStatusIn(String itemId, List<OrderStatus> statuses);

    List<OrderTicket> findByBuyerIdOrSellerIdOrderByCreatedAtDesc(String buyer, String seller);

    interface TradeCount {
        String getAccountId();

        long getTotal();
    }

    @Query(
            """
            select a.id as accountId, count(o) as total from UserAccount a
            join OrderTicket o on (a.id = o.buyerId or a.id = o.sellerId)
            where a.id in :accountIds and o.status = COMPLETED group by a.id
            """)
    List<TradeCount> completedTradeCounts(java.util.Set<String> accountIds);

    @Modifying(clearAutomatically = true)
    @Query(
            """
            update OrderTicket o set o.status = PENDING_HANDOVER,
                o.agreedDeliveryTime = :deliveryTime, o.agreedDeliveryPlace = :place
            where o.id = :id and o.status = PENDING_SELLER_CONFIRM
            """)
    int accept(String id, LocalDateTime deliveryTime, String place);

    @Modifying(clearAutomatically = true)
    @Query(
            """
update OrderTicket o set o.status = CANCELLED, o.cancelledAt = :now, o.cancelReason = :reason
where o.id = :id and o.status = PENDING_SELLER_CONFIRM
    and (:checkExpiry = false or o.createdAt <= :deadline)
""")
    int cancelPending(
            String id,
            String reason,
            LocalDateTime now,
            boolean checkExpiry,
            LocalDateTime deadline);

    @Modifying(clearAutomatically = true)
    @Query(
            """
            update OrderTicket o set o.status = COMPLETED, o.completedAt = :now
            where o.id = :id and o.status = PENDING_HANDOVER
            """)
    int complete(String id, LocalDateTime now);

    @Modifying(clearAutomatically = true)
    @Query(
            "update OrderTicket o set o.paidOffline = true where o.id = :id and o.status <>"
                + " CANCELLED and o.paidOffline = false")
    int markPaid(String id);

    @Query(
            "select o.id from OrderTicket o where o.status = PENDING_SELLER_CONFIRM and o.createdAt"
                + " <= :deadline order by o.id")
    List<String> expiredIds(LocalDateTime deadline);
}
