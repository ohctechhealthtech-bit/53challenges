package com.fiftythree.challenges.signoff;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** A host-requested challenge awaiting, or given, the host's sign-off. Table: migration/ddl/004-host-signoff.sql. */
@Entity
@Table(name = "host_signoff")
public class HostSignoffEntity {

  @Id
  @Column(name = "id", length = 24, nullable = false)
  private String id;

  @Column(name = "challenge_id", length = 64, nullable = false)
  private String challengeId;

  @Column(name = "request_id", length = 64)
  private String requestId;

  @Column(name = "request_source", length = 16, nullable = false)
  private String requestSource;

  @Column(name = "host_email", length = 255, nullable = false)
  private String hostEmail;

  @Column(name = "challenge_title", length = 255)
  private String challengeTitle;

  @Column(name = "status", length = 24, nullable = false)
  private String status;

  @Column(name = "checklist", columnDefinition = "TEXT")
  private String checklist;

  @Column(name = "signed_name", length = 255)
  private String signedName;

  @Column(name = "signed_by", length = 255)
  private String signedBy;

  @Column(name = "signed_at")
  private Instant signedAt;

  @Column(name = "registered_by", length = 255)
  private String registeredBy;

  @Column(name = "created_date")
  private Instant createdDate;

  @Column(name = "updated_date")
  private Instant updatedDate;

  public String getId() { return id; }
  public void setId(String id) { this.id = id; }
  public String getChallengeId() { return challengeId; }
  public void setChallengeId(String challengeId) { this.challengeId = challengeId; }
  public String getRequestId() { return requestId; }
  public void setRequestId(String requestId) { this.requestId = requestId; }
  public String getRequestSource() { return requestSource; }
  public void setRequestSource(String requestSource) { this.requestSource = requestSource; }
  public String getHostEmail() { return hostEmail; }
  public void setHostEmail(String hostEmail) { this.hostEmail = hostEmail; }
  public String getChallengeTitle() { return challengeTitle; }
  public void setChallengeTitle(String challengeTitle) { this.challengeTitle = challengeTitle; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public String getChecklist() { return checklist; }
  public void setChecklist(String checklist) { this.checklist = checklist; }
  public String getSignedName() { return signedName; }
  public void setSignedName(String signedName) { this.signedName = signedName; }
  public String getSignedBy() { return signedBy; }
  public void setSignedBy(String signedBy) { this.signedBy = signedBy; }
  public Instant getSignedAt() { return signedAt; }
  public void setSignedAt(Instant signedAt) { this.signedAt = signedAt; }
  public String getRegisteredBy() { return registeredBy; }
  public void setRegisteredBy(String registeredBy) { this.registeredBy = registeredBy; }
  public Instant getCreatedDate() { return createdDate; }
  public void setCreatedDate(Instant createdDate) { this.createdDate = createdDate; }
  public Instant getUpdatedDate() { return updatedDate; }
  public void setUpdatedDate(Instant updatedDate) { this.updatedDate = updatedDate; }
}
