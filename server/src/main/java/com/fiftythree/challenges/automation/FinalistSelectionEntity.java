package com.fiftythree.challenges.automation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;

/**
 * The finalist list chosen from the frozen vote. Table:
 * migration/ddl/018-competition-automation.sql.
 *
 * <p>status: confirmed (entries are marked finalists), review_required (the
 * published tie-break could not separate entries at the cut-off) or
 * integrity_review (excluded votes could change who qualifies).
 */
@Entity
@Table(name = "finalist_selection")
public class FinalistSelectionEntity {
  @Id @Column(name = "challenge_id") private String challengeId;
  @Column(name = "version") private Integer version;
  @Column(name = "status") private String status;
  @Column(name = "finalist_count") private Integer finalistCount;
  @Column(name = "tie_break") private String tieBreak;
  /** JSON array of entry ids, in finishing order. */
  @Column(name = "finalists", columnDefinition = "LONGTEXT") private String finalists;
  /** JSON array: the full ranking with each entry's votes and outcome. */
  @Column(name = "ranking", columnDefinition = "LONGTEXT") private String ranking;
  @Column(name = "reason", columnDefinition = "TEXT") private String reason;
  @Column(name = "snapshot_hash") private String snapshotHash;
  @Column(name = "selected_at") private Instant selectedAt;
  @Column(name = "confirmed_at") private Instant confirmedAt;
  @Column(name = "confirmed_by") private String confirmedBy;
  @Version @Column(name = "lock_version") private Long lockVersion;

  public String getChallengeId() { return challengeId; }
  public void setChallengeId(String v) { challengeId = v; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer v) { version = v; }
  public String getStatus() { return status; }
  public void setStatus(String v) { status = v; }
  public Integer getFinalistCount() { return finalistCount; }
  public void setFinalistCount(Integer v) { finalistCount = v; }
  public String getTieBreak() { return tieBreak; }
  public void setTieBreak(String v) { tieBreak = v; }
  public String getFinalists() { return finalists; }
  public void setFinalists(String v) { finalists = v; }
  public String getRanking() { return ranking; }
  public void setRanking(String v) { ranking = v; }
  public String getReason() { return reason; }
  public void setReason(String v) { reason = v; }
  public String getSnapshotHash() { return snapshotHash; }
  public void setSnapshotHash(String v) { snapshotHash = v; }
  public Instant getSelectedAt() { return selectedAt; }
  public void setSelectedAt(Instant v) { selectedAt = v; }
  public Instant getConfirmedAt() { return confirmedAt; }
  public void setConfirmedAt(Instant v) { confirmedAt = v; }
  public String getConfirmedBy() { return confirmedBy; }
  public void setConfirmedBy(String v) { confirmedBy = v; }
  public Long getLockVersion() { return lockVersion; }
  public void setLockVersion(Long v) { lockVersion = v; }
}
