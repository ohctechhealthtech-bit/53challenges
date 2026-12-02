package com.fiftythree.challenges.security;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** A session id ended by logout. Table: migration/ddl/014-session-denylist.sql. */
@Entity
@Table(name = "session_denylist")
public class SessionDenylistEntity {
  @Id
  @Column(name = "jti", length = 64, nullable = false)
  private String jti;

  @Column(name = "email", length = 191)
  private String email;

  @Column(name = "expires_at", nullable = false)
  private Instant expiresAt;

  @Column(name = "created_date", nullable = false)
  private Instant createdDate;

  public String getJti() { return jti; }
  public void setJti(String v) { this.jti = v; }
  public String getEmail() { return email; }
  public void setEmail(String v) { this.email = v; }
  public Instant getExpiresAt() { return expiresAt; }
  public void setExpiresAt(Instant v) { this.expiresAt = v; }
  public Instant getCreatedDate() { return createdDate; }
  public void setCreatedDate(Instant v) { this.createdDate = v; }
}
