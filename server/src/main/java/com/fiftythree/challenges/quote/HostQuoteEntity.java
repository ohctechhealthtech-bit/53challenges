package com.fiftythree.challenges.quote;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** A quote and payment link sent to a host applicant. Table: migration/ddl/003-host-quote.sql. */
@Entity
@Table(name = "host_quote")
public class HostQuoteEntity {

  @Id
  @Column(name = "id", length = 24, nullable = false)
  private String id;

  @Column(name = "request_id", length = 64, nullable = false)
  private String requestId;

  @Column(name = "request_source", length = 16, nullable = false)
  private String requestSource;

  @Column(name = "contact_email", length = 255, nullable = false)
  private String contactEmail;

  @Column(name = "contact_name", length = 255)
  private String contactName;

  @Column(name = "title", length = 255)
  private String title;

  @Column(name = "amount_cents", nullable = false)
  private long amountCents;

  @Column(name = "currency", length = 8, nullable = false)
  private String currency;

  @Column(name = "notes", columnDefinition = "TEXT")
  private String notes;

  @Column(name = "stripe_session_id", length = 255)
  private String stripeSessionId;

  @Column(name = "payment_url", columnDefinition = "TEXT")
  private String paymentUrl;

  @Column(name = "expires_at")
  private Instant expiresAt;

  @Column(name = "status", length = 16, nullable = false)
  private String status;

  @Column(name = "email_sent", nullable = false)
  private boolean emailSent;

  @Column(name = "sent_at")
  private Instant sentAt;

  @Column(name = "paid_at")
  private Instant paidAt;

  @Column(name = "sent_by", length = 255)
  private String sentBy;

  @Column(name = "created_date")
  private Instant createdDate;

  @Column(name = "updated_date")
  private Instant updatedDate;

  public String getId() { return id; }
  public void setId(String id) { this.id = id; }
  public String getRequestId() { return requestId; }
  public void setRequestId(String requestId) { this.requestId = requestId; }
  public String getRequestSource() { return requestSource; }
  public void setRequestSource(String requestSource) { this.requestSource = requestSource; }
  public String getContactEmail() { return contactEmail; }
  public void setContactEmail(String contactEmail) { this.contactEmail = contactEmail; }
  public String getContactName() { return contactName; }
  public void setContactName(String contactName) { this.contactName = contactName; }
  public String getTitle() { return title; }
  public void setTitle(String title) { this.title = title; }
  public long getAmountCents() { return amountCents; }
  public void setAmountCents(long amountCents) { this.amountCents = amountCents; }
  public String getCurrency() { return currency; }
  public void setCurrency(String currency) { this.currency = currency; }
  public String getNotes() { return notes; }
  public void setNotes(String notes) { this.notes = notes; }
  public String getStripeSessionId() { return stripeSessionId; }
  public void setStripeSessionId(String stripeSessionId) { this.stripeSessionId = stripeSessionId; }
  public String getPaymentUrl() { return paymentUrl; }
  public void setPaymentUrl(String paymentUrl) { this.paymentUrl = paymentUrl; }
  public Instant getExpiresAt() { return expiresAt; }
  public void setExpiresAt(Instant expiresAt) { this.expiresAt = expiresAt; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public boolean isEmailSent() { return emailSent; }
  public void setEmailSent(boolean emailSent) { this.emailSent = emailSent; }
  public Instant getSentAt() { return sentAt; }
  public void setSentAt(Instant sentAt) { this.sentAt = sentAt; }
  public Instant getPaidAt() { return paidAt; }
  public void setPaidAt(Instant paidAt) { this.paidAt = paidAt; }
  public String getSentBy() { return sentBy; }
  public void setSentBy(String sentBy) { this.sentBy = sentBy; }
  public Instant getCreatedDate() { return createdDate; }
  public void setCreatedDate(Instant createdDate) { this.createdDate = createdDate; }
  public Instant getUpdatedDate() { return updatedDate; }
  public void setUpdatedDate(Instant updatedDate) { this.updatedDate = updatedDate; }
}
