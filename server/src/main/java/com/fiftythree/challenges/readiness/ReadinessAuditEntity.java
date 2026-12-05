package com.fiftythree.challenges.readiness;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** Append-only audit trail of readiness. Table: migration/ddl/017-readiness.sql. */
@Entity
@Table(name = "readiness_audit")
public class ReadinessAuditEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "id")
  private Long id;

  @Column(name = "challenge_id", length = 64)
  private String challengeId;

  @Column(name = "event", length = 64, nullable = false)
  private String event;

  @Column(name = "detail", columnDefinition = "LONGTEXT")
  private String detail;

  @Column(name = "actor", length = 255)
  private String actor;

  @Column(name = "created_date", nullable = false)
  private Instant createdDate;

  public Long getId() { return id; }
  public String getChallengeId() { return challengeId; }
  public void setChallengeId(String v) { this.challengeId = v; }
  public String getEvent() { return event; }
  public void setEvent(String v) { this.event = v; }
  public String getDetail() { return detail; }
  public void setDetail(String v) { this.detail = v; }
  public String getActor() { return actor; }
  public void setActor(String v) { this.actor = v; }
  public Instant getCreatedDate() { return createdDate; }
  public void setCreatedDate(Instant v) { this.createdDate = v; }
}
