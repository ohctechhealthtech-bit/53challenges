package com.fiftythree.challenges.results;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import jakarta.persistence.Version;

/** The results record of one challenge. Table: migration/ddl/016-results-and-winners.sql. */
@Entity
@Table(name = "challenge_result")
public class ChallengeResultEntity {

  @Id
  @Column(name = "challenge_id")
  private String challengeId;

  @Column(name = "status")
  private String status;

  @Column(name = "result_version")
  private Integer resultVersion;

  @Column(name = "rules_version")
  private Integer rulesVersion;

  @Column(name = "calculation", columnDefinition = "LONGTEXT")
  private String calculation;

  @Column(name = "calculation_hash")
  private String calculationHash;

  @Column(name = "calculated_at")
  private Instant calculatedAt;

  @Column(name = "submitted_by")
  private String submittedBy;

  @Column(name = "submitted_at")
  private Instant submittedAt;

  @Column(name = "approved_by")
  private String approvedBy;

  @Column(name = "approved_at")
  private Instant approvedAt;

  @Column(name = "published_by")
  private String publishedBy;

  @Column(name = "published_at")
  private Instant publishedAt;

  @Version
  @Column(name = "lock_version")
  private Long lockVersion;

  @Column(name = "updated_date")
  private Instant updatedDate;

  public String getChallengeId() { return challengeId; }
  public void setChallengeId(String v) { this.challengeId = v; }
  public String getStatus() { return status; }
  public void setStatus(String v) { this.status = v; }
  public Integer getResultVersion() { return resultVersion; }
  public void setResultVersion(Integer v) { this.resultVersion = v; }
  public Integer getRulesVersion() { return rulesVersion; }
  public void setRulesVersion(Integer v) { this.rulesVersion = v; }
  public String getCalculation() { return calculation; }
  public void setCalculation(String v) { this.calculation = v; }
  public String getCalculationHash() { return calculationHash; }
  public void setCalculationHash(String v) { this.calculationHash = v; }
  public Instant getCalculatedAt() { return calculatedAt; }
  public void setCalculatedAt(Instant v) { this.calculatedAt = v; }
  public String getSubmittedBy() { return submittedBy; }
  public void setSubmittedBy(String v) { this.submittedBy = v; }
  public Instant getSubmittedAt() { return submittedAt; }
  public void setSubmittedAt(Instant v) { this.submittedAt = v; }
  public String getApprovedBy() { return approvedBy; }
  public void setApprovedBy(String v) { this.approvedBy = v; }
  public Instant getApprovedAt() { return approvedAt; }
  public void setApprovedAt(Instant v) { this.approvedAt = v; }
  public String getPublishedBy() { return publishedBy; }
  public void setPublishedBy(String v) { this.publishedBy = v; }
  public Instant getPublishedAt() { return publishedAt; }
  public void setPublishedAt(Instant v) { this.publishedAt = v; }
  public Long getLockVersion() { return lockVersion; }
  public void setLockVersion(Long v) { this.lockVersion = v; }
  public Instant getUpdatedDate() { return updatedDate; }
  public void setUpdatedDate(Instant v) { this.updatedDate = v; }
}
