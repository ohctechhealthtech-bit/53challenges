package com.fiftythree.challenges.results;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** One vote in a tie-break voting round. Table: migration/ddl/016-results-and-winners.sql. */
@Entity
@Table(name = "tie_break_vote")
public class TieBreakVoteEntity {

  @Id
  @Column(name = "id")
  private String id;

  @Column(name = "resolution_id")
  private String resolutionId;

  @Column(name = "entry_id")
  private String entryId;

  @Column(name = "voter_email")
  private String voterEmail;

  @Column(name = "created_date")
  private Instant createdDate;

  public String getId() { return id; }
  public void setId(String v) { this.id = v; }
  public String getResolutionId() { return resolutionId; }
  public void setResolutionId(String v) { this.resolutionId = v; }
  public String getEntryId() { return entryId; }
  public void setEntryId(String v) { this.entryId = v; }
  public String getVoterEmail() { return voterEmail; }
  public void setVoterEmail(String v) { this.voterEmail = v; }
  public Instant getCreatedDate() { return createdDate; }
  public void setCreatedDate(Instant v) { this.createdDate = v; }
}
