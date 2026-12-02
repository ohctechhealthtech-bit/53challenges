package com.fiftythree.challenges.security;

import java.time.Instant;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface SessionDenylistRepository extends JpaRepository<SessionDenylistEntity, String> {
  @Modifying
  @Transactional
  @Query("delete from SessionDenylistEntity r where r.expiresAt < :now")
  int deleteExpired(@Param("now") Instant now);
}
