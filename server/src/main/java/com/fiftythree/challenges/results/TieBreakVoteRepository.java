package com.fiftythree.challenges.results;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TieBreakVoteRepository extends JpaRepository<TieBreakVoteEntity, String> {
  @Query("select v from TieBreakVoteEntity v where v.resolutionId = :resolutionId")
  List<TieBreakVoteEntity> findFor(@Param("resolutionId") String resolutionId);
}
