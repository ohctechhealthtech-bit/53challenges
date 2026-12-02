package com.fiftythree.challenges.catalog;

import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ChallengeSettingsRepository extends JpaRepository<ChallengeSettingsEntity, String> {

  /** Entry totals per challenge: [challengeId, entries, pending]. */
  @Query("select e.challengeId, count(e), "
      + "sum(case when e.status = 'pending' then 1 else 0 end) "
      + "from EntryEntity e where e.challengeId in :ids group by e.challengeId")
  List<Object[]> entryCounts(@Param("ids") Collection<String> ids);
}
