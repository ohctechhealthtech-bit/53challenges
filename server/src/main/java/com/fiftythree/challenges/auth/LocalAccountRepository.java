package com.fiftythree.challenges.auth;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LocalAccountRepository extends JpaRepository<LocalAccountEntity, String> {

  /** Addresses are stored lower-cased, so callers pass a normalised address. */
  Optional<LocalAccountEntity> findByEmail(String email);

  Optional<LocalAccountEntity> findByResetTokenHash(String resetTokenHash);

  /** Retention: sign-ups never confirmed (an email and a password hash nobody uses). */
  @org.springframework.data.jpa.repository.Modifying
  @org.springframework.transaction.annotation.Transactional
  @org.springframework.data.jpa.repository.Query(
      "delete from LocalAccountEntity a where a.emailVerified = false and a.createdDate < :cutoff")
  int deleteUnconfirmedOlderThan(@org.springframework.data.repository.query.Param("cutoff") java.time.Instant cutoff);
}
