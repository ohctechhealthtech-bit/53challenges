package com.fiftythree.challenges.viral;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;

/** Consent and video checks recorded with an entry to a viral challenge. Table: 007. */
@Entity
@Table(name = "viral_entry_check")
public class ViralEntryCheckEntity {

  @Id
  @Column(name = "id", length = 24, nullable = false)
  private String id;

  @Column(name = "challenge_id", length = 64, nullable = false)
  private String challengeId;

  @Column(name = "entry_id", length = 64)
  private String entryId;

  @Column(name = "entrant_email", length = 255, nullable = false)
  private String entrantEmail;

  @Column(name = "caption", length = 500)
  private String caption;

  @Column(name = "video_url", length = 1024)
  private String videoUrl;

  @Column(name = "duration_seconds", precision = 6, scale = 2)
  private BigDecimal durationSeconds;

  @Column(name = "size_bytes")
  private Long sizeBytes;

  @Column(name = "content_type", length = 100)
  private String contentType;

  @Column(name = "involves_children", nullable = false)
  private Boolean involvesChildren;

  @Column(name = "guardian_confirmed", nullable = false)
  private Boolean guardianConfirmed;

  @Column(name = "participants_consent", nullable = false)
  private Boolean participantsConsent;

  @Column(name = "public_display_consent", nullable = false)
  private Boolean publicDisplayConsent;

  @Column(name = "rules_accepted", nullable = false)
  private Boolean rulesAccepted;

  @Column(name = "created_date", nullable = false)
  private Instant createdDate;

  public String getId() { return id; }
  public void setId(String v) { this.id = v; }
  public String getChallengeId() { return challengeId; }
  public void setChallengeId(String v) { this.challengeId = v; }
  public String getEntryId() { return entryId; }
  public void setEntryId(String v) { this.entryId = v; }
  public String getEntrantEmail() { return entrantEmail; }
  public void setEntrantEmail(String v) { this.entrantEmail = v; }
  public String getCaption() { return caption; }
  public void setCaption(String v) { this.caption = v; }
  public String getVideoUrl() { return videoUrl; }
  public void setVideoUrl(String v) { this.videoUrl = v; }
  public BigDecimal getDurationSeconds() { return durationSeconds; }
  public void setDurationSeconds(BigDecimal v) { this.durationSeconds = v; }
  public Long getSizeBytes() { return sizeBytes; }
  public void setSizeBytes(Long v) { this.sizeBytes = v; }
  public String getContentType() { return contentType; }
  public void setContentType(String v) { this.contentType = v; }
  public Boolean getInvolvesChildren() { return involvesChildren; }
  public void setInvolvesChildren(Boolean v) { this.involvesChildren = v; }
  public Boolean getGuardianConfirmed() { return guardianConfirmed; }
  public void setGuardianConfirmed(Boolean v) { this.guardianConfirmed = v; }
  public Boolean getParticipantsConsent() { return participantsConsent; }
  public void setParticipantsConsent(Boolean v) { this.participantsConsent = v; }
  public Boolean getPublicDisplayConsent() { return publicDisplayConsent; }
  public void setPublicDisplayConsent(Boolean v) { this.publicDisplayConsent = v; }
  public Boolean getRulesAccepted() { return rulesAccepted; }
  public void setRulesAccepted(Boolean v) { this.rulesAccepted = v; }
  public Instant getCreatedDate() { return createdDate; }
  public void setCreatedDate(Instant v) { this.createdDate = v; }
}
