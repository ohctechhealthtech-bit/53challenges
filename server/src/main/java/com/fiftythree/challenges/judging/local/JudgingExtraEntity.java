package com.fiftythree.challenges.judging.local;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.time.Instant;
import java.util.Objects;

/** One JSON document of judging details. Table: migration/ddl/015-judging-extra.sql. */
@Entity
@Table(name = "judging_extra")
@IdClass(JudgingExtraEntity.Key.class)
public class JudgingExtraEntity {

  public static class Key implements Serializable {
    private String kind;
    private String itemId;

    public Key() {}

    public Key(String kind, String itemId) {
      this.kind = kind;
      this.itemId = itemId;
    }

    @Override
    public boolean equals(Object o) {
      return o instanceof Key k && Objects.equals(kind, k.kind) && Objects.equals(itemId, k.itemId);
    }

    @Override
    public int hashCode() {
      return Objects.hash(kind, itemId);
    }
  }

  @Id
  @Column(name = "kind", length = 32, nullable = false)
  private String kind;

  @Id
  @Column(name = "item_id", length = 64, nullable = false)
  private String itemId;

  @Column(name = "content", columnDefinition = "LONGTEXT", nullable = false)
  private String content;

  @Column(name = "updated_by", length = 255)
  private String updatedBy;

  @Column(name = "updated_date", nullable = false)
  private Instant updatedDate;

  public String getKind() { return kind; }
  public void setKind(String v) { this.kind = v; }
  public String getItemId() { return itemId; }
  public void setItemId(String v) { this.itemId = v; }
  public String getContent() { return content; }
  public void setContent(String v) { this.content = v; }
  public String getUpdatedBy() { return updatedBy; }
  public void setUpdatedBy(String v) { this.updatedBy = v; }
  public Instant getUpdatedDate() { return updatedDate; }
  public void setUpdatedDate(Instant v) { this.updatedDate = v; }
}
