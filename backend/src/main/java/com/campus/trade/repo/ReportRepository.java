package com.campus.trade.repo;

import com.campus.trade.domain.*;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface ReportRepository
        extends JpaRepository<ReportTicket, String>, JpaSpecificationExecutor<ReportTicket> {
    List<ReportTicket> findByStatusAndIdGreaterThanOrderById(ReportStatus status, String lastId, Pageable limit);

    List<ReportTicket> findByReporterIdOrderByCreatedAtDesc(String reporterId);

    @Query("select r.id from ReportTicket r where r.reporterId=:user and r.id in :ids")
    java.util.Set<String> ownedIds(@Param("user") String user, @Param("ids") List<String> ids);

    /** BR-12：举报人 24 小时滚动窗口内的举报，用于同对象去重。 */
    List<ReportTicket> findByReporterIdAndCreatedAtAfter(
            String reporterId, LocalDateTime after);

    long countByStatus(ReportStatus status);

    /** ST-28：证据不足且超过补充期限的举报。 */
    @Query("select r.id from ReportTicket r where r.status = :status and r.evidenceRequested = true "
            + "and r.evidenceDeadline < :cutoff order by r.id")
    List<String> findExpiredEvidenceIds(@Param("status") ReportStatus status, @Param("cutoff") LocalDateTime cutoff);

    /** ST-34：7 日申诉期届满且无人申诉的处置单。 */
    List<ReportTicket> findByStatusAndResolvedAtBefore(
            ReportStatus status, LocalDateTime cutoff);

    @Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from ReportTicket r where r.id = :id")
    Optional<ReportTicket> findByIdForUpdate(@Param("id") String id);

}
