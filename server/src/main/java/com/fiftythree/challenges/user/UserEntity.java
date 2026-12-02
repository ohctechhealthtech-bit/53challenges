package com.fiftythree.challenges.user;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * The app's own User record. It carries the role only — credentials live in the
 * upstream Challenge API, which is why login is delegated rather than checked
 * here. Maps to the `user` table from migration/sql/schema.sql.
 */
@Entity
@Table(name = "user")
public class UserEntity {

  @Id
  @Column(name = "id", length = 24, nullable = false)
  private String id;

  @Column(name = "role", length = 64)
  private String role;

  /**
   * Base44's User rows carry the account email in a system column. Kept
   * nullable so a row without one does not break the lookup.
   */
  @Column(name = "email", length = 255)
  private String email;

  // Columns the table always had; mapped for user management (suspend,
  // names, join date). Nullable on the table, so old rows read as null.
  @Column(name = "full_name", length = 255)
  private String fullName;

  @Column(name = "disabled")
  private Boolean disabled;

  @Column(name = "disabled_reason", length = 255)
  private String disabledReason;

  @Column(name = "created_date")
  private java.time.Instant createdDate;

  @Column(name = "updated_date")
  private java.time.Instant updatedDate;

  @Column(name = "is_sample", nullable = false)
  private boolean isSample;

  public String getFullName() { return fullName; }
  public void setFullName(String fullName) { this.fullName = fullName; }
  public boolean isDisabled() { return Boolean.TRUE.equals(disabled); }
  public void setDisabled(Boolean disabled) { this.disabled = disabled; }
  public String getDisabledReason() { return disabledReason; }
  public void setDisabledReason(String disabledReason) { this.disabledReason = disabledReason; }
  public java.time.Instant getCreatedDate() { return createdDate; }
  public void setCreatedDate(java.time.Instant createdDate) { this.createdDate = createdDate; }
  public java.time.Instant getUpdatedDate() { return updatedDate; }
  public void setUpdatedDate(java.time.Instant updatedDate) { this.updatedDate = updatedDate; }
  public boolean isSample() { return isSample; }
  public void setIsSample(boolean isSample) { this.isSample = isSample; }

  public String getId() {
    return id;
  }

  public void setId(String id) {
    this.id = id;
  }

  public String getRole() {
    return role;
  }

  public void setRole(String role) {
    this.role = role;
  }

  public String getEmail() {
    return email;
  }

  public void setEmail(String email) {
    this.email = email;
  }
}
