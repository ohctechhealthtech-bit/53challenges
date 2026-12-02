package com.fiftythree.challenges.results;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** One step in a challenge results audit trail. Table: migration/ddl/016-results-and-winners.sql. */
@Entity
@Table(name = "result_audit")
public class ResultAuditEntity {

  @Id
  @Column(name = "id")
  private String id;

  @Column(name = "challenge_id")
  private String challengeId;

  @Column(name = "result_version")
  private Integer resultVersion;

  @Column(name = "at")
  private Instant at;

  @Column(name = "actor")
  private String actor;

  @Column(name = "action")
  private String action;

  @Column(name = "reason", columnDefinition = "LONGTEXT")
  private String reason;

  @Column(name = "detail", columnDefinition = "LONGTEXT")
  private String detail;

  public String getId() { return id; }
  public void setId(String v) { this.id = v; }
  public String getChallengeId() { return challengeId; }
  public void setChallengeId(String v) { this.challengeId = v; }
  public Integer getResultVersion() { return resultVersion; }
  public void setResultVersion(Integer v) { this.resultVersion = v; }
  public Instant getAt() { return at; }
  public void setAt(Instant v) { this.at = v; }
  public String getActor() { return actor; }
  public void setActor(String v) { this.actor = v; }
  public String getAction() { return action; }
  public void setAction(String v) { this.action = v; }
  public String getReason() { return reason; }
  public void setReason(String v) { this.reason = v; }
  public String getDetail() { return detail; }
  public void setDetail(String v) { this.detail = v; }
}
