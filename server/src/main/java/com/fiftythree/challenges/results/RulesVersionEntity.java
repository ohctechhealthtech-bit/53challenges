package com.fiftythree.challenges.results;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import jakarta.persistence.IdClass;
import java.io.Serializable;
import java.util.Objects;

/** A published version of a challenge competition rules. Table: migration/ddl/016-results-and-winners.sql. */
@Entity
@Table(name = "competition_rules_version")
@IdClass(RulesVersionEntity.Key.class)
public class RulesVersionEntity {
  public static class Key implements Serializable {
    private String challengeId;
    private Integer version;
    public Key() {}
    public Key(String challengeId, Integer version) {
      this.challengeId = challengeId;
      this.version = version;
    }
    @Override public boolean equals(Object o) { return o instanceof Key k && Objects.equals(challengeId, k.challengeId) && Objects.equals(version, k.version); }
    @Override public int hashCode() { return Objects.hash(challengeId, version); }
  }

  @Id
  @Column(name = "challenge_id")
  private String challengeId;

  @Id
  @Column(name = "version")
  private Integer version;

  @Column(name = "content", columnDefinition = "LONGTEXT")
  private String content;

  @Column(name = "reason", columnDefinition = "LONGTEXT")
  private String reason;

  @Column(name = "created_by")
  private String createdBy;

  @Column(name = "created_date")
  private Instant createdDate;

  public String getChallengeId() { return challengeId; }
  public void setChallengeId(String v) { this.challengeId = v; }
  public Integer getVersion() { return version; }
  public void setVersion(Integer v) { this.version = v; }
  public String getContent() { return content; }
  public void setContent(String v) { this.content = v; }
  public String getReason() { return reason; }
  public void setReason(String v) { this.reason = v; }
  public String getCreatedBy() { return createdBy; }
  public void setCreatedBy(String v) { this.createdBy = v; }
  public Instant getCreatedDate() { return createdDate; }
  public void setCreatedDate(Instant v) { this.createdDate = v; }
}
