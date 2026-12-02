package com.fiftythree.challenges.viral;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** A 53 Second Viral challenge and its content. Table: migration/ddl/007-viral-challenges.sql. */
@Entity
@Table(name = "viral_challenge")
public class ViralChallengeEntity {

  @Id
  @Column(name = "id", length = 24, nullable = false)
  private String id;

  @Column(name = "slug", length = 120, nullable = false)
  private String slug;

  @Column(name = "title", length = 255, nullable = false)
  private String title;

  @Column(name = "status", length = 16, nullable = false)
  private String status;

  @Column(name = "content", columnDefinition = "LONGTEXT", nullable = false)
  private String content;

  @Column(name = "upstream_challenge_id", length = 64)
  private String upstreamChallengeId;

  @Column(name = "featured", nullable = false)
  private Boolean featured;

  @Column(name = "sort_order", nullable = false)
  private Integer sortOrder;

  @Column(name = "created_by", length = 255)
  private String createdBy;

  @Column(name = "created_date", nullable = false)
  private Instant createdDate;

  @Column(name = "updated_date")
  private Instant updatedDate;

  public String getId() { return id; }
  public void setId(String v) { this.id = v; }
  public String getSlug() { return slug; }
  public void setSlug(String v) { this.slug = v; }
  public String getTitle() { return title; }
  public void setTitle(String v) { this.title = v; }
  public String getStatus() { return status; }
  public void setStatus(String v) { this.status = v; }
  public String getContent() { return content; }
  public void setContent(String v) { this.content = v; }
  public String getUpstreamChallengeId() { return upstreamChallengeId; }
  public void setUpstreamChallengeId(String v) { this.upstreamChallengeId = v; }
  public Boolean getFeatured() { return featured; }
  public void setFeatured(Boolean v) { this.featured = v; }
  public Integer getSortOrder() { return sortOrder; }
  public void setSortOrder(Integer v) { this.sortOrder = v; }
  public String getCreatedBy() { return createdBy; }
  public void setCreatedBy(String v) { this.createdBy = v; }
  public Instant getCreatedDate() { return createdDate; }
  public void setCreatedDate(Instant v) { this.createdDate = v; }
  public Instant getUpdatedDate() { return updatedDate; }
  public void setUpdatedDate(Instant v) { this.updatedDate = v; }
}
