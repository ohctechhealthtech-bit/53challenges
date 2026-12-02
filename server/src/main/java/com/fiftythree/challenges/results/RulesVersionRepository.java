package com.fiftythree.challenges.results;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RulesVersionRepository extends JpaRepository<RulesVersionEntity, RulesVersionEntity.Key> {
  @Query("select r from RulesVersionEntity r where r.challengeId = :challengeId order by r.version desc")
  List<RulesVersionEntity> findFor(@Param("challengeId") String challengeId);
}
