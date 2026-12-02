package com.fiftythree.challenges.media;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** Page media and play steps for one challenge. Table: migration/ddl/009-challenge-media.sql. */
@Entity
@Table(name = "challenge_media")
public class ChallengeMediaEntity {

  @Id
  @Column(name = "challenge_id", length = 64, nullable = false)
  private String challengeId;

  @Column(name = "content", columnDefinition = "LONGTEXT", nullable = false)
  private String content;

  @Column(name = "updated_by", length = 255)
  private String updatedBy;

  @Column(name = "updated_date", nullable = false)
  private Instant updatedDate;

  public String getChallengeId() { return challengeId; }
  public void setChallengeId(String v) { this.challengeId = v; }
  public String getContent() { return content; }
  public void setContent(String v) { this.content = v; }
  public String getUpdatedBy() { return updatedBy; }
  public void setUpdatedBy(String v) { this.updatedBy = v; }
  public Instant getUpdatedDate() { return updatedDate; }
  public void setUpdatedDate(Instant v) { this.updatedDate = v; }
}
