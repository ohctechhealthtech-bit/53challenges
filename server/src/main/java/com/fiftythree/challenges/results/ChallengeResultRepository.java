package com.fiftythree.challenges.results;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ChallengeResultRepository extends JpaRepository<ChallengeResultEntity, String> {
  List<ChallengeResultEntity> findByStatus(String status);
}
