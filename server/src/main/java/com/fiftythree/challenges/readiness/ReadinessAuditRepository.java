package com.fiftythree.challenges.readiness;

import java.util.List;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Top-level on purpose: Spring Data does not register nested repository interfaces. */
public interface ReadinessAuditRepository extends JpaRepository<ReadinessAuditEntity, Long> {

  @Query("select a from ReadinessAuditEntity a where a.challengeId = :challengeId order by a.id desc")
  List<ReadinessAuditEntity> findRecent(@Param("challengeId") String challengeId, Limit limit);
}
