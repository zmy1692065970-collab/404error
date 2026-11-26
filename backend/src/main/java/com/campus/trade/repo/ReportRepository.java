package com.campus.trade.repo;

import com.campus.trade.domain.*;
import org.springframework.data.jpa.repository.JpaRepository;
import java.time.LocalDateTime;
import java.util.List;

/** 举报单数据访问。 */
public interface ReportRepository extends JpaRepository<ReportTicket, String>
{
    /** 按状态查举报，按时间倒序 */
    List<ReportTicket> findByStatusOrderByCreatedAtDesc(ReportStatus status);
    /** 判断该举报人最近一段时间内是否已举报过同一商品（24 小时去重用） */
    boolean existsByReporterIdAndReportedItemIdAndCreatedAtAfter(String reporterId, String reportedItemId, LocalDateTime after);
    /** 同上，针对被举报用户 */
    boolean existsByReporterIdAndReportedUserIdAndCreatedAtAfter(String reporterId, String reportedUserId, LocalDateTime after);
}