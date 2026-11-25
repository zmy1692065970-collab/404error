package com.campus.trade.repo;

import com.campus.trade.domain.Review;
import org.springframework.data.jpa.repository.JpaRepository;

/** 评价数据访问。 */
public interface ReviewRepository extends JpaRepository<Review, String>
{
    /** 判断某人是否已对该订单评过价（防止重复评价） */
    boolean existsByOrderIdAndReviewerId(String orderId, String reviewerId);
}