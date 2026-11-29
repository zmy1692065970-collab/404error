package com.campus.trade.repo;

import com.campus.trade.domain.*;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface AppealRepository extends JpaRepository<Appeal, String> {

    Optional<Appeal> findBySanctionId(String sanctionId);

    Optional<Appeal> findByReportId(String reportId);

    List<Appeal> findByStatusOrderByCreatedAtDesc(AppealStatus status);

    List<Appeal> findByAppellantIdOrderByCreatedAtDesc(String appellantId);

    long countByStatus(AppealStatus status);

    @Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Appeal a where a.id = :id")
    Optional<Appeal> findByIdForUpdate(@Param("id") String id);
}
