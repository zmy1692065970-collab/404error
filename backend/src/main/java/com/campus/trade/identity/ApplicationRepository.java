package com.campus.trade.identity;

import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.*;

public interface ApplicationRepository extends JpaRepository<AuthApplication, String> {
    @Query("select a.userId from AuthApplication a where a.id = :id")
    Optional<String> ownerOf(@Param("id") String id);

    Optional<AuthApplication> findFirstByUserIdOrderBySubmittedAtDesc(String userId);

    List<AuthApplication> findByStageOrderBySubmittedAt(AuthApplication.Stage stage);

    List<AuthApplication> findByStageAndLastAttemptAtBefore(
            AuthApplication.Stage stage, LocalDateTime time);
}
