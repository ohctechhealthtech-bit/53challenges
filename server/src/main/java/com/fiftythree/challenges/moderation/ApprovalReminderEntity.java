package com.fiftythree.challenges.moderation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** When a reviewer was last reminded. Table: migration/ddl/005-approval-reminder.sql. */
@Entity
@Table(name = "approval_reminder")
public class ApprovalReminderEntity {

  @Id
  @Column(name = "recipient_email", length = 255, nullable = false)
  private String recipientEmail;

  @Column(name = "last_sent_at", nullable = false)
  private Instant lastSentAt;

  @Column(name = "last_count", nullable = false)
  private int lastCount;

  @Column(name = "updated_date")
  private Instant updatedDate;

  public String getRecipientEmail() { return recipientEmail; }
  public void setRecipientEmail(String recipientEmail) { this.recipientEmail = recipientEmail; }
  public Instant getLastSentAt() { return lastSentAt; }
  public void setLastSentAt(Instant lastSentAt) { this.lastSentAt = lastSentAt; }
  public int getLastCount() { return lastCount; }
  public void setLastCount(int lastCount) { this.lastCount = lastCount; }
  public Instant getUpdatedDate() { return updatedDate; }
  public void setUpdatedDate(Instant updatedDate) { this.updatedDate = updatedDate; }
}
