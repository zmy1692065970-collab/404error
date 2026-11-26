package com.campus.trade.repo;

import com.campus.trade.domain.*;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface ReportRepository extends JpaRepository<ReportTicket, String> {
    List<ReportTicket> findByStatusOrderByCreatedAtDesc(ReportStatus status);

    List<ReportTicket> findByReporterIdOrderByCreatedAtDesc(String reporterId);

    /** BR-12：举报人 24 小时滚动窗口内的举报，用于同对象去重。 */
    List<ReportTicket> findByReporterIdAndCreatedAtAfter(
            String reporterId, LocalDateTime after);

    long countByStatus(ReportStatus status);

    /** ST-28：证据不足且超过补充期限的举报。 */
    List<ReportTicket> findByStatusAndEvidenceDeadlineBefore(
            ReportStatus status, LocalDateTime cutoff);

    /** ST-34：7 日申诉期届满且无人申诉的处置单。 */
    List<ReportTicket> findByStatusAndResolvedAtBefore(
            ReportStatus status, LocalDateTime cutoff);

    @Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from ReportTicket r where r.id = :id")
    Optional<ReportTicket> findByIdForUpdate(@Param("id") String id);

    /** 管理端组合查询：条件均可为空。 */
    @Query(
            """
            select r from ReportTicket r
            where (:status is null or r.status = :status)
              and (:targetType is null or r.targetType = :targetType)
              and (:reporterId is null or r.reporterId = :reporterId)
              and (:reportedUserId is null or r.reportedUserId = :reportedUserId)
              and (:from is null or r.createdAt >= :from)
              and (:to is null or r.createdAt <= :to)
            order by r.createdAt desc, r.id desc
            """)
    List<ReportTicket> search(
            @Param("status") ReportStatus status,
            @Param("targetType") ReportTarget targetType,
            @Param("reporterId") String reporterId,
            @Param("reportedUserId") String reportedUserId,
            @Param("from") LocalDateTime from,
            @Param("to") LocalDateTime to);
}
