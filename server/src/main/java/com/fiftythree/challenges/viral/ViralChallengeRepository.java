package com.fiftythree.challenges.viral;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ViralChallengeRepository extends JpaRepository<ViralChallengeEntity, String> {

  Optional<ViralChallengeEntity> findBySlug(String slug);

  Optional<ViralChallengeEntity> findFirstByUpstreamChallengeId(String upstreamChallengeId);

  List<ViralChallengeEntity> findByStatusOrderBySortOrderAscCreatedDateAsc(String status);

  List<ViralChallengeEntity> findAllByOrderBySortOrderAscCreatedDateAsc();
}
