package com.fiftythree.challenges.security;

import com.fiftythree.challenges.entity.SessionRevocationEntity;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SessionRevocationRepository extends JpaRepository<SessionRevocationEntity, String> {

  /** Retention: once every session it could block has expired anyway. */
  @org.springframework.data.jpa.repository.Modifying
  @org.springframework.transaction.annotation.Transactional
  @org.springframework.data.jpa.repository.Query(
      "delete from SessionRevocationEntity r where r.validAfter < :cutoff")
  int deleteOlderThan(@org.springframework.data.repository.query.Param("cutoff") java.time.Instant cutoff);
}
