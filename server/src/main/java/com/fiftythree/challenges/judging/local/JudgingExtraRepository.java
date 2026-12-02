package com.fiftythree.challenges.judging.local;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface JudgingExtraRepository
    extends JpaRepository<JudgingExtraEntity, JudgingExtraEntity.Key> {

  @Query("select e from JudgingExtraEntity e where e.kind = :kind")
  List<JudgingExtraEntity> findByKind(@Param("kind") String kind);
}
