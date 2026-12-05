package com.fiftythree.challenges.automation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;

/** One run of one scheduled job. Table: migration/ddl/018-competition-automation.sql. */
@Entity
@Table(name = "job_run")
public class JobRunEntity {
  @Id @Column(name = "id") private String id;
  @Column(name = "job") private String job;
  @Column(name = "run_key") private String runKey;
  @Column(name = "status") private String status;
  @Column(name = "attempts") private Integer attempts;
  @Column(name = "started_at") private Instant startedAt;
  @Column(name = "finished_at") private Instant finishedAt;
  @Column(name = "next_attempt_at") private Instant nextAttemptAt;
  @Column(name = "last_error", columnDefinition = "TEXT") private String lastError;
  @Column(name = "detail", columnDefinition = "LONGTEXT") private String detail;
  @Version @Column(name = "lock_version") private Long lockVersion;
  @Column(name = "created_date") private Instant createdDate;
  @Column(name = "updated_date") private Instant updatedDate;

  public String getId() { return id; }
  public void setId(String v) { id = v; }
  public String getJob() { return job; }
  public void setJob(String v) { job = v; }
  public String getRunKey() { return runKey; }
  public void setRunKey(String v) { runKey = v; }
  public String getStatus() { return status; }
  public void setStatus(String v) { status = v; }
  public Integer getAttempts() { return attempts; }
  public void setAttempts(Integer v) { attempts = v; }
  public Instant getStartedAt() { return startedAt; }
  public void setStartedAt(Instant v) { startedAt = v; }
  public Instant getFinishedAt() { return finishedAt; }
  public void setFinishedAt(Instant v) { finishedAt = v; }
  public Instant getNextAttemptAt() { return nextAttemptAt; }
  public void setNextAttemptAt(Instant v) { nextAttemptAt = v; }
  public String getLastError() { return lastError; }
  public void setLastError(String v) { lastError = v; }
  public String getDetail() { return detail; }
  public void setDetail(String v) { detail = v; }
  public Long getLockVersion() { return lockVersion; }
  public void setLockVersion(Long v) { lockVersion = v; }
  public Instant getCreatedDate() { return createdDate; }
  public void setCreatedDate(Instant v) { createdDate = v; }
  public Instant getUpdatedDate() { return updatedDate; }
  public void setUpdatedDate(Instant v) { updatedDate = v; }
}
