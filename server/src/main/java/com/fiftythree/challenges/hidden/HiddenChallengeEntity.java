package com.fiftythree.challenges.hidden;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** A platform challenge this site never shows. Table: migration/ddl/008-hidden-challenge.sql. */
@Entity
@Table(name = "hidden_challenge")
public class HiddenChallengeEntity {

  @Id
  @Column(name = "challenge_id", length = 64, nullable = false)
  private String challengeId;

  @Column(name = "title", length = 255)
  private String title;

  @Column(name = "reason", length = 255)
  private String reason;

  @Column(name = "hidden_by", length = 255)
  private String hiddenBy;

  @Column(name = "created_date", nullable = false)
  private Instant createdDate;

  public String getChallengeId() { return challengeId; }
  public void setChallengeId(String v) { this.challengeId = v; }
  public String getTitle() { return title; }
  public void setTitle(String v) { this.title = v; }
  public String getReason() { return reason; }
  public void setReason(String v) { this.reason = v; }
  public String getHiddenBy() { return hiddenBy; }
  public void setHiddenBy(String v) { this.hiddenBy = v; }
  public Instant getCreatedDate() { return createdDate; }
  public void setCreatedDate(Instant v) { this.createdDate = v; }
}
