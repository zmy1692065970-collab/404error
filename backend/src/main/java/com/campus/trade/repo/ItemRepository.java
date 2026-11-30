package com.campus.trade.repo;

import com.campus.trade.domain.*;

import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

import java.util.*;

public interface ItemRepository extends JpaRepository<Item, String>, JpaSpecificationExecutor<Item> {
    @Query("select i.sellerId from Item i where i.id = :id")
    Optional<String> sellerIdOf(String id);

    long countBySellerIdAndStatusIn(String sellerId, Collection<ItemStatus> statuses);

    List<Item> findBySellerIdOrderByCreatedAtDesc(String sellerId);

    List<Item> findByStatusOrderByCreatedAtDesc(ItemStatus status);

    List<Item> findByStatusAndIdGreaterThanOrderById(ItemStatus status, String lastId, Pageable limit);


    @Modifying(clearAutomatically = true)
    @Query("update Item i set i.status = :next, i.version = i.version + 1 where i.id = :id and i.status = :expected")
    int transition(String id, ItemStatus expected, ItemStatus next);

    /** 锁在调用方的事务内持有，用于串行处理同一件商品的交易状态变更。 */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from Item i where i.id=:id")
    Optional<Item> findByIdForUpdate(@Param("id") String id);
}
