package com.fiftythree.challenges.results;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ChallengeWinnerRepository extends JpaRepository<ChallengeWinnerEntity, String> {
  @Query("select w from ChallengeWinnerEntity w where w.challengeId = :challengeId "
      + "and w.resultVersion = :version order by w.awardKey asc, w.place asc, w.jointIndex asc")
  List<ChallengeWinnerEntity> findFor(@Param("challengeId") String challengeId, @Param("version") int version);
}
