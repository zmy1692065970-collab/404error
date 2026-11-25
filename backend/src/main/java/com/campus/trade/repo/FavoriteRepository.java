package com.campus.trade.repo;

import com.campus.trade.domain.Favorite;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.*;

/** 收藏关系数据访问。 */
public interface FavoriteRepository extends JpaRepository<Favorite, String>
{
    /** 查某人对某商品的收藏记录，用于判断是否已收藏 */
    Optional<Favorite> findByUserIdAndItemId(String userId, String itemId);
    /** 某人的全部收藏 */
    List<Favorite> findByUserId(String userId);
}