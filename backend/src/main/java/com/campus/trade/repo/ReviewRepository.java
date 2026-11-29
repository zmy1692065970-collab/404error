package com.campus.trade.repo;

import com.campus.trade.domain.Review;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.Set;

public interface ReviewRepository extends JpaRepository<Review, String> {
    boolean existsByOrderIdAndReviewerId(String orderId, String reviewerId);

    List<Review> findByOrderIdIn(List<String> orderIds);

    interface RatingSummary {
        String getAccountId();
        long getReviewCount();
        Double getAverageRating();
        long getOneStar();
        long getTwoStars();
        long getThreeStars();
        long getFourStars();
        long getFiveStars();
    }

    @Query("""
            select r.revieweeId as accountId, count(r) as reviewCount, avg(r.rating) as averageRating,
                sum(case when r.rating = 1 then 1 else 0 end) as oneStar,
                sum(case when r.rating = 2 then 1 else 0 end) as twoStars,
                sum(case when r.rating = 3 then 1 else 0 end) as threeStars,
                sum(case when r.rating = 4 then 1 else 0 end) as fourStars,
                sum(case when r.rating = 5 then 1 else 0 end) as fiveStars
            from Review r where r.revieweeId in :accounts group by r.revieweeId
            """)
    List<RatingSummary> receivedRatings(@Param("accounts") Set<String> accounts);
}
