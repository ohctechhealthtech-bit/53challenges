package com.fiftythree.challenges.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** Sessions for this email issued before {@code validAfter} are no longer accepted. */
@Entity
@Table(name = "session_revocation")
public class SessionRevocationEntity {

  @Id
  @Column(name = "email", length = 191, nullable = false)
  private String email;

  @Column(name = "valid_after", nullable = false)
  private Instant validAfter;

  public String getEmail() { return email; }
  public void setEmail(String email) { this.email = email; }
  public Instant getValidAfter() { return validAfter; }
  public void setValidAfter(Instant validAfter) { this.validAfter = validAfter; }
}
