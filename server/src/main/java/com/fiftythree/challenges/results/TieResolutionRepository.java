package com.fiftythree.challenges.results;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TieResolutionRepository extends JpaRepository<TieResolutionEntity, String> {
  @Query("select t from TieResolutionEntity t where t.challengeId = :challengeId "
      + "and t.resultVersion = :version order by t.openedAt asc, t.id asc")
  List<TieResolutionEntity> findFor(@Param("challengeId") String challengeId, @Param("version") int version);
}
