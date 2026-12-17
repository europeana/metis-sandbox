package eu.europeana.metis.sandbox.batch.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

/**
 * XML shared by executions that process the same version of a dataset record.
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Immutable
@Entity
@Table(schema = "engine_record", indexes = @Index(name = "idx_execrecordcontent_dataset", columnList = "datasetId"))
public class ExecutionRecordContent {

  @Id
  @GeneratedValue
  private Long id;

  @Column(nullable = false, length = 50)
  private String datasetId;

  @Column(nullable = false, columnDefinition = "TEXT")
  private String recordData;

  /**
   * Constructor.
   *
   * @param datasetId the identifier of the dataset that owns the record
   * @param recordData the XML content of this record version
   */
  public ExecutionRecordContent(String datasetId, String recordData) {
    this.datasetId = datasetId;
    this.recordData = recordData;
  }
}
