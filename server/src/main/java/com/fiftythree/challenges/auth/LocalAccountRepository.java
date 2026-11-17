package com.fiftythree.challenges.auth;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LocalAccountRepository extends JpaRepository<LocalAccountEntity, String> {

  /** Addresses are stored lower-cased, so callers pass a normalised address. */
  Optional<LocalAccountEntity> findByEmail(String email);

  Optional<LocalAccountEntity> findByResetTokenHash(String resetTokenHash);
}
