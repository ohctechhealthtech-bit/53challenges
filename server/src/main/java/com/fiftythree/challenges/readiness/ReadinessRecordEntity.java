package com.fiftythree.challenges.readiness;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * One readiness document. Table: migration/ddl/017-readiness.sql.
 *
 * <p>{@code kind} says what it is:
 * <ul>
 *   <li>{@code platform}: a platform-level record (insurance policy, policy
 *       document, staff member, payment/tax/child-safety configuration,
 *       template); {@code challenge_id} is empty and challenges inherit it;
 *   <li>{@code approval}: a person's verification of one requirement;
 *   <li>{@code evidence}: the result of one technical readiness check;
 *   <li>{@code task}: an auto-generated task, closed when its requirement is met;
 *   <li>{@code notification}: a critical-issue notice;
 *   <li>{@code snapshot}: the last evaluation (for idempotent change detection);
 *   <li>{@code grandfather}: marks a challenge already live when readiness first saw it;
 *   <li>{@code acceptance}: a policy acceptance on a challenge;
 *   <li>{@code config}: admin settings such as the category weights.
 * </ul>
 */
@Entity
@Table(name = "readiness_record")
public class ReadinessRecordEntity {

  @Id
  @Column(name = "id", length = 191, nullable = false)
  private String id;

  @Column(name = "kind", length = 32, nullable = false)
  private String kind;

  @Column(name = "challenge_id", length = 64)
  private String challengeId;

  @Column(name = "content", columnDefinition = "LONGTEXT", nullable = false)
  private String content;

  @Column(name = "updated_by", length = 255)
  private String updatedBy;

  @Column(name = "updated_date", nullable = false)
  private Instant updatedDate;

  public String getId() { return id; }
  public void setId(String v) { this.id = v; }
  public String getKind() { return kind; }
  public void setKind(String v) { this.kind = v; }
  public String getChallengeId() { return challengeId; }
  public void setChallengeId(String v) { this.challengeId = v; }
  public String getContent() { return content; }
  public void setContent(String v) { this.content = v; }
  public String getUpdatedBy() { return updatedBy; }
  public void setUpdatedBy(String v) { this.updatedBy = v; }
  public Instant getUpdatedDate() { return updatedDate; }
  public void setUpdatedDate(Instant v) { this.updatedDate = v; }
}
