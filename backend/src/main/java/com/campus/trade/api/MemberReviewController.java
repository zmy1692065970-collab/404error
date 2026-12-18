package com.campus.trade.api;

import com.campus.trade.repo.ReviewRepository;
import com.campus.trade.repo.UserRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

@RestController
@RequestMapping("/api/members")
public class MemberReviewController {
    private static final int PAGE_SIZE = 10;
    private final UserRepository users;
    private final ReviewRepository reviews;
    private final JdbcTemplate db;

    public MemberReviewController(UserRepository users, ReviewRepository reviews, JdbcTemplate db) {
        this.users = users;
        this.reviews = reviews;
        this.db = db;
    }

    public record Entry(String author, String memberRole, int rating, String content, LocalDate date) {}
    public record Profile(String nickname, String college, long total, Double average, List<Entry> entries, int pageSize) {}

    @GetMapping("/{id}/reviews")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ApiResponse<Profile> profile(@PathVariable String id, @RequestParam(defaultValue = "1") int page) {
        if (page < 1) throw BusinessError.input("页码须大于零");
        var member = users.findPublicProfilesByIdIn(List.of(id)).stream().findFirst()
                .orElseThrow(() -> BusinessError.missing("用户不存在"));
        var stats = reviews.receivedRatings(Set.of(id)).stream().findFirst();
        var entries = db.query("""
                SELECT CASE WHEN r.anonymous THEN '匿名用户' ELSE COALESCE(u.nickname, '校园用户') END AS author,
                       CASE WHEN o.seller_id=r.reviewee_id THEN 'SELLER' ELSE 'BUYER' END AS member_role,
                       r.rating, r.content, CAST(r.created_at AS DATE) AS review_date
                FROM review r JOIN order_ticket o ON o.id=r.order_id
                LEFT JOIN user_account u ON u.id=r.reviewer_id
                WHERE r.reviewee_id=? ORDER BY r.created_at DESC, r.id DESC LIMIT ? OFFSET ?
                """, (rs, i) -> new Entry(rs.getString("author"), rs.getString("member_role"), rs.getInt("rating"),
                        rs.getString("content"), rs.getObject("review_date", LocalDate.class)), id, PAGE_SIZE, (page-1L)*PAGE_SIZE);
        return ApiResponse.ok(new Profile(member.getNickname(), member.getCollege(),
                stats.map(ReviewRepository.RatingSummary::getReviewCount).orElse(0L),
                stats.map(ReviewRepository.RatingSummary::getAverageRating).orElse(null), entries, PAGE_SIZE));
    }
}
