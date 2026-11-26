package com.campus.trade.repo;

import com.campus.trade.domain.*;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ReportRepository extends JpaRepository<ReportTicket, String> {
    List<ReportTicket> findByStatusOrderByCreatedAtDesc(ReportStatus status);

    boolean existsByReporterIdAndReportedItemIdAndCreatedAtAfter(
        String reporterId,
        String reportedItemId,
        LocalDateTime after
    );

    boolean existsByReporterIdAndReportedUserIdAndCreatedAtAfter(
        String reporterId,
        String reportedUserId,
        LocalDateTime after
    );
}
