package com.campus.trade.repo;

import com.campus.trade.domain.*;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface SanctionRepository
        extends JpaRepository<Sanction, String>, JpaSpecificationExecutor<Sanction> {

    List<Sanction> findByReportIdOrderByExecutedAtDesc(String reportId);

    List<Sanction> findByStatusOrderByExecutedAtDesc(SanctionStatus status);

    List<Sanction> findByTargetUserIdOrderByExecutedAtDesc(String userId);

    long countByType(SanctionType type);

    long countByStatus(SanctionStatus status);

    boolean existsByTargetUserIdAndStatusAndType(
            String targetUserId, SanctionStatus status, SanctionType type);

    /** Q-17 ②：该商品或其卖家账号上是否仍有未到期的生效处置。 */
    @Query(
            """
            select count(s) > 0 from Sanction s
            where s.status = :status
              and (s.targetItemId = :itemId or (s.targetItemId is null and s.targetUserId = :userId))
            """)
    boolean existsActiveAffecting(
            @Param("itemId") String itemId,
            @Param("userId") String userId,
            @Param("status") SanctionStatus status);

    /** 期限届满的限权/封禁/下架处置，由日扫描解除。 */
    List<Sanction> findByStatusAndEndsAtBefore(SanctionStatus status, LocalDateTime cutoff);

}
