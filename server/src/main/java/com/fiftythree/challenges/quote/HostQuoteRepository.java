package com.fiftythree.challenges.quote;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface HostQuoteRepository extends JpaRepository<HostQuoteEntity, String> {

  /** The current quote for a request: the most recently created one. */
  Optional<HostQuoteEntity> findFirstByRequestIdOrderByCreatedDateDesc(String requestId);

  List<HostQuoteEntity> findByRequestIdAndStatus(String requestId, String status);
}
