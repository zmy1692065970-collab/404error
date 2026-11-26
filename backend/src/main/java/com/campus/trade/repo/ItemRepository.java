package com.campus.trade.repo;

import com.campus.trade.domain.*;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

import java.util.*;

public interface ItemRepository extends JpaRepository<Item, String> {
    long countBySellerIdAndStatusIn(String sellerId, Collection<ItemStatus> statuses);

    List<Item> findBySellerIdOrderByCreatedAtDesc(String sellerId);

    List<Item> findByStatusOrderByCreatedAtDesc(ItemStatus status);

    @Query(
            "select i from Item i where i.status=:status and (lower(i.title) like"
                + " lower(concat('%',:q,'%')) or lower(i.description) like"
                + " lower(concat('%',:q,'%'))) and (:category = '' or i.categoryId=:category) order"
                + " by i.createdAt desc")
    List<Item> search(
            @Param("status") ItemStatus status,
            @Param("q") String q,
            @Param("category") String category);

    /** 锁在调用方的事务内持有，用于串行处理同一件商品的交易状态变更。 */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from Item i where i.id=:id")
    Optional<Item> findByIdForUpdate(@Param("id") String id);
}
