package com.fiftythree.challenges.auth;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * An account created on this site through "Create account".
 * Table: migration/ddl/002-local-account.sql.
 *
 * <p>Never serialised to a client: it holds a password hash and a code hash.
 */
@Entity
@Table(name = "local_account")
public class LocalAccountEntity {

  @Id
  @Column(name = "id", length = 24, nullable = false)
  private String id;

  @Column(name = "email", length = 255, nullable = false)
  private String email;

  @Column(name = "full_name", length = 255)
  private String fullName;

  @Column(name = "password_hash", length = 100, nullable = false)
  private String passwordHash;

  @Column(name = "email_verified", nullable = false)
  private boolean emailVerified;

  @Column(name = "code_hash", length = 64)
  private String codeHash;

  @Column(name = "code_expires_at")
  private Instant codeExpiresAt;

  @Column(name = "code_sent_at")
  private Instant codeSentAt;

  @Column(name = "code_attempts", nullable = false)
  private int codeAttempts;

  @Column(name = "verified_at")
  private Instant verifiedAt;

  @Column(name = "reset_token_hash", length = 64)
  private String resetTokenHash;

  @Column(name = "reset_expires_at")
  private Instant resetExpiresAt;

  @Column(name = "created_date")
  private Instant createdDate;

  @Column(name = "updated_date")
  private Instant updatedDate;

  public String getId() { return id; }
  public void setId(String id) { this.id = id; }
  public String getEmail() { return email; }
  public void setEmail(String email) { this.email = email; }
  public String getFullName() { return fullName; }
  public void setFullName(String fullName) { this.fullName = fullName; }
  public String getPasswordHash() { return passwordHash; }
  public void setPasswordHash(String passwordHash) { this.passwordHash = passwordHash; }
  public boolean isEmailVerified() { return emailVerified; }
  public void setEmailVerified(boolean emailVerified) { this.emailVerified = emailVerified; }
  public String getCodeHash() { return codeHash; }
  public void setCodeHash(String codeHash) { this.codeHash = codeHash; }
  public Instant getCodeExpiresAt() { return codeExpiresAt; }
  public void setCodeExpiresAt(Instant codeExpiresAt) { this.codeExpiresAt = codeExpiresAt; }
  public Instant getCodeSentAt() { return codeSentAt; }
  public void setCodeSentAt(Instant codeSentAt) { this.codeSentAt = codeSentAt; }
  public int getCodeAttempts() { return codeAttempts; }
  public void setCodeAttempts(int codeAttempts) { this.codeAttempts = codeAttempts; }
  public Instant getVerifiedAt() { return verifiedAt; }
  public void setVerifiedAt(Instant verifiedAt) { this.verifiedAt = verifiedAt; }
  public String getResetTokenHash() { return resetTokenHash; }
  public void setResetTokenHash(String resetTokenHash) { this.resetTokenHash = resetTokenHash; }
  public Instant getResetExpiresAt() { return resetExpiresAt; }
  public void setResetExpiresAt(Instant resetExpiresAt) { this.resetExpiresAt = resetExpiresAt; }
  public Instant getCreatedDate() { return createdDate; }
  public void setCreatedDate(Instant createdDate) { this.createdDate = createdDate; }
  public Instant getUpdatedDate() { return updatedDate; }
  public void setUpdatedDate(Instant updatedDate) { this.updatedDate = updatedDate; }
}
