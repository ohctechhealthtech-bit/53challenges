package com.fiftythree.challenges.automation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * The verified public vote, frozen when voting closed. Table:
 * migration/ddl/018-competition-automation.sql. Its existence closes voting
 * for good: no vote is cast or taken back once a challenge has one.
 */
@Entity
@Table(name = "vote_snapshot")
public class VoteSnapshotEntity {
  @Id @Column(name = "challenge_id") private String challengeId;
  @Column(name = "frozen_at") private Instant frozenAt;
  @Column(name = "voting_closed_at") private Instant votingClosedAt;
  @Column(name = "total_valid") private Long totalValid;
  @Column(name = "total_excluded") private Long totalExcluded;
  /** JSON object: entry id to verified vote count. */
  @Column(name = "totals", columnDefinition = "LONGTEXT") private String totals;
  /** JSON object: entry id to excluded vote count. */
  @Column(name = "excluded_totals", columnDefinition = "LONGTEXT") private String excludedTotals;
  @Column(name = "snapshot_hash") private String snapshotHash;
  @Column(name = "created_by") private String createdBy;

  public String getChallengeId() { return challengeId; }
  public void setChallengeId(String v) { challengeId = v; }
  public Instant getFrozenAt() { return frozenAt; }
  public void setFrozenAt(Instant v) { frozenAt = v; }
  public Instant getVotingClosedAt() { return votingClosedAt; }
  public void setVotingClosedAt(Instant v) { votingClosedAt = v; }
  public Long getTotalValid() { return totalValid; }
  public void setTotalValid(Long v) { totalValid = v; }
  public Long getTotalExcluded() { return totalExcluded; }
  public void setTotalExcluded(Long v) { totalExcluded = v; }
  public String getTotals() { return totals; }
  public void setTotals(String v) { totals = v; }
  public String getExcludedTotals() { return excludedTotals; }
  public void setExcludedTotals(String v) { excludedTotals = v; }
  public String getSnapshotHash() { return snapshotHash; }
  public void setSnapshotHash(String v) { snapshotHash = v; }
  public String getCreatedBy() { return createdBy; }
  public void setCreatedBy(String v) { createdBy = v; }
}
