package com.campus.trade.repo;

import com.campus.trade.domain.Favorite;
import java.util.*;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FavoriteRepository extends JpaRepository<Favorite, String> {
    Optional<Favorite> findByUserIdAndItemId(String userId, String itemId);
    List<Favorite> findByItemIdAndWatchedPriceIsNotNull(String itemId);
    List<Favorite> findByUserIdOrderByCreatedAtDescIdDesc(String userId);
}
