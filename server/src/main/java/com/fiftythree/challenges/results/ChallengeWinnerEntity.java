package com.fiftythree.challenges.results;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** One winner of one award, in one result version. Table: migration/ddl/016-results-and-winners.sql. */
@Entity
@Table(name = "challenge_winner")
public class ChallengeWinnerEntity {

  @Id
  @Column(name = "id")
  private String id;

  @Column(name = "challenge_id")
  private String challengeId;

  @Column(name = "award_key")
  private String awardKey;

  @Column(name = "result_version")
  private Integer resultVersion;

  @Column(name = "entry_id")
  private String entryId;

  @Column(name = "place")
  private Integer place;

  @Column(name = "joint_index")
  private Integer jointIndex;

  @Column(name = "max_places")
  private Integer maxPlaces;

  @Column(name = "score")
  private Double score;

  @Column(name = "basis")
  private String basis;

  @Column(name = "created_date")
  private Instant createdDate;

  public String getId() { return id; }
  public void setId(String v) { this.id = v; }
  public String getChallengeId() { return challengeId; }
  public void setChallengeId(String v) { this.challengeId = v; }
  public String getAwardKey() { return awardKey; }
  public void setAwardKey(String v) { this.awardKey = v; }
  public Integer getResultVersion() { return resultVersion; }
  public void setResultVersion(Integer v) { this.resultVersion = v; }
  public String getEntryId() { return entryId; }
  public void setEntryId(String v) { this.entryId = v; }
  public Integer getPlace() { return place; }
  public void setPlace(Integer v) { this.place = v; }
  public Integer getJointIndex() { return jointIndex; }
  public void setJointIndex(Integer v) { this.jointIndex = v; }
  public Integer getMaxPlaces() { return maxPlaces; }
  public void setMaxPlaces(Integer v) { this.maxPlaces = v; }
  public Double getScore() { return score; }
  public void setScore(Double v) { this.score = v; }
  public String getBasis() { return basis; }
  public void setBasis(String v) { this.basis = v; }
  public Instant getCreatedDate() { return createdDate; }
  public void setCreatedDate(Instant v) { this.createdDate = v; }
}
