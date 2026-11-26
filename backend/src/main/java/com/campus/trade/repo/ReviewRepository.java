package com.campus.trade.repo;

import com.campus.trade.domain.Review;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ReviewRepository extends JpaRepository<Review, String> {
    boolean existsByOrderIdAndReviewerId(String orderId, String reviewerId);
}
