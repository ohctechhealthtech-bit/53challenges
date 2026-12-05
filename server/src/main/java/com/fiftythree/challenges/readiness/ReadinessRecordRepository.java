package com.fiftythree.challenges.readiness;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Top-level on purpose: Spring Data does not register nested repository interfaces. */
public interface ReadinessRecordRepository extends JpaRepository<ReadinessRecordEntity, String> {

  @Query("select r from ReadinessRecordEntity r where r.kind = :kind order by r.id")
  List<ReadinessRecordEntity> findByKind(@Param("kind") String kind);

  @Query("select r from ReadinessRecordEntity r where r.kind = :kind and r.challengeId = :challengeId order by r.id")
  List<ReadinessRecordEntity> findByKindAndChallenge(@Param("kind") String kind,
      @Param("challengeId") String challengeId);
}
