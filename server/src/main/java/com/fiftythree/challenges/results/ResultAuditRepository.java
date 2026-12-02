package com.fiftythree.challenges.results;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ResultAuditRepository extends JpaRepository<ResultAuditEntity, String> {
  @Query("select a from ResultAuditEntity a where a.challengeId = :challengeId order by a.at desc, a.id desc")
  List<ResultAuditEntity> findFor(@Param("challengeId") String challengeId);
}
