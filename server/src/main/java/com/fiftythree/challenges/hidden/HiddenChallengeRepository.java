package com.fiftythree.challenges.hidden;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface HiddenChallengeRepository extends JpaRepository<HiddenChallengeEntity, String> {

  List<HiddenChallengeEntity> findAllByOrderByCreatedDateDesc();
}
