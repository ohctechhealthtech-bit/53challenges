package com.fiftythree.challenges.signoff;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface HostSignoffRepository extends JpaRepository<HostSignoffEntity, String> {

  Optional<HostSignoffEntity> findByChallengeId(String challengeId);

  List<HostSignoffEntity> findByChallengeIdIn(Collection<String> challengeIds);

  /** Addresses are stored lower-cased. */
  List<HostSignoffEntity> findByHostEmailOrderByCreatedDateDesc(String hostEmail);
}
