package com.fiftythree.challenges.results;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import jakarta.persistence.Version;

/** How an unresolved tie is being settled. Table: migration/ddl/016-results-and-winners.sql. */
@Entity
@Table(name = "tie_resolution")
public class TieResolutionEntity {

  @Id
  @Column(name = "id")
  private String id;

  @Column(name = "challenge_id")
  private String challengeId;

  @Column(name = "award_key")
  private String awardKey;

  @Column(name = "result_version")
  private Integer resultVersion;

  @Column(name = "place")
  private Integer place;

  @Column(name = "entry_ids", columnDefinition = "LONGTEXT")
  private String entryIds;

  @Column(name = "method")
  private String method;

  @Column(name = "status")
  private String status;

  @Column(name = "winner_entry_id")
  private String winnerEntryId;

  @Column(name = "reason", columnDefinition = "LONGTEXT")
  private String reason;

  @Column(name = "evidence", columnDefinition = "LONGTEXT")
  private String evidence;

  @Column(name = "opened_by")
  private String openedBy;

  @Column(name = "opened_at")
  private Instant openedAt;

  @Column(name = "round_ends_at")
  private Instant roundEndsAt;

  @Column(name = "proposed_by")
  private String proposedBy;

  @Column(name = "proposed_at")
  private Instant proposedAt;

  @Column(name = "approved_by")
  private String approvedBy;

  @Column(name = "approved_at")
  private Instant approvedAt;

  @Version
  @Column(name = "lock_version")
  private Long lockVersion;

  public String getId() { return id; }
  public void setId(String v) { this.id = v; }
  public String getChallengeId() { return challengeId; }
  public void setChallengeId(String v) { this.challengeId = v; }
  public String getAwardKey() { return awardKey; }
  public void setAwardKey(String v) { this.awardKey = v; }
  public Integer getResultVersion() { return resultVersion; }
  public void setResultVersion(Integer v) { this.resultVersion = v; }
  public Integer getPlace() { return place; }
  public void setPlace(Integer v) { this.place = v; }
  public String getEntryIds() { return entryIds; }
  public void setEntryIds(String v) { this.entryIds = v; }
  public String getMethod() { return method; }
  public void setMethod(String v) { this.method = v; }
  public String getStatus() { return status; }
  public void setStatus(String v) { this.status = v; }
  public String getWinnerEntryId() { return winnerEntryId; }
  public void setWinnerEntryId(String v) { this.winnerEntryId = v; }
  public String getReason() { return reason; }
  public void setReason(String v) { this.reason = v; }
  public String getEvidence() { return evidence; }
  public void setEvidence(String v) { this.evidence = v; }
  public String getOpenedBy() { return openedBy; }
  public void setOpenedBy(String v) { this.openedBy = v; }
  public Instant getOpenedAt() { return openedAt; }
  public void setOpenedAt(Instant v) { this.openedAt = v; }
  public Instant getRoundEndsAt() { return roundEndsAt; }
  public void setRoundEndsAt(Instant v) { this.roundEndsAt = v; }
  public String getProposedBy() { return proposedBy; }
  public void setProposedBy(String v) { this.proposedBy = v; }
  public Instant getProposedAt() { return proposedAt; }
  public void setProposedAt(Instant v) { this.proposedAt = v; }
  public String getApprovedBy() { return approvedBy; }
  public void setApprovedBy(String v) { this.approvedBy = v; }
  public Instant getApprovedAt() { return approvedAt; }
  public void setApprovedAt(Instant v) { this.approvedAt = v; }
  public Long getLockVersion() { return lockVersion; }
  public void setLockVersion(Long v) { this.lockVersion = v; }
}
