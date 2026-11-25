package com.campus.trade.repo;

import com.campus.trade.domain.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;
import java.util.*;

/**
 * 商品数据访问：常规查询 + 两条自定义 JPQL。
 * 下单/结算等需要防并发的地方必须用 findByIdForUpdate（悲观锁）。
 */
public interface ItemRepository extends JpaRepository<Item, String>
{
    /** 按状态查商品，按创建时间倒序（管理端用） */
    List<Item> findByStatusOrderByCreatedAtDesc(ItemStatus status);
    /**
     * 关键词 + 分类搜索：q、category 均可为空（为空则不加该条件），
     * 关键词同时对标题和描述做忽略大小写的模糊匹配。
     */
    @Query("select i from Item i where i.status=:status and (:q is null or lower(i.title) like lower(concat('%',:q,'%')) or lower(i.description) like lower(concat('%',:q,'%'))) and (:category is null or i.categoryId=:category) order by i.createdAt desc")
    List<Item> search(@Param("status") ItemStatus status, @Param("q") String q, @Param("category") String category);
    /**
     * 加写锁读取商品（SELECT ... FOR UPDATE），用于下单/释放商品时防止并发超卖。
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from Item i where i.id=:id")
    Optional<Item> findByIdForUpdate(@Param("id") String id);
}