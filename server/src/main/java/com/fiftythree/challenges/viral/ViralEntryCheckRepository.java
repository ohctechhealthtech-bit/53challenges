package com.fiftythree.challenges.viral;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ViralEntryCheckRepository extends JpaRepository<ViralEntryCheckEntity, String> {

  List<ViralEntryCheckEntity> findByChallengeIdOrderByCreatedDateDesc(String challengeId);
}
