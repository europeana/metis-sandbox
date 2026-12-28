package eu.europeana.metis.sandbox.batch.repository;

import eu.europeana.metis.sandbox.batch.entity.ExecutionRecord;
import eu.europeana.metis.sandbox.batch.entity.ExecutionRecordIdentifier;
import eu.europeana.metis.sandbox.batch.reader.DefaultRepositoryItemReader;
import jakarta.persistence.QueryHint;
import java.util.List;
import java.util.stream.Stream;
import org.hibernate.jpa.HibernateHints;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/**
 * Repository interface for managing {@link ExecutionRecord} entities.
 */
@Repository
public interface ExecutionRecordRepository extends JpaRepository<ExecutionRecord, Long> {

  /**
   * Retrieves a paginated list of ExecutionRecord entities based on dataset ID and executionRun ID excluding duplicates.
   *
   * <p>This is used by the {@link DefaultRepositoryItemReader} therefore it is marked as unused from the IDE.
   *
   * @param datasetId The ID of the dataset.
   * @param executionId The ID of the executionRun.
   * @param pageable The paging configuration, including page number and size.
   * @return A paginated list of ExecutionRecord entities excluding duplicates matching the criteria.
   */
  @Query("""
      SELECT r
      FROM ExecutionRecord r
      JOIN (
          SELECT MIN(r2.id) AS id
          FROM ExecutionRecord r2
          WHERE r2.executionRun.datasetId = :datasetId
            AND r2.executionRun.executionId = :executionId
          GROUP BY r2.identifier.recordId
      ) sub ON r.id = sub.id
      ORDER BY r.id
      """)
  @EntityGraph(attributePaths = "executionRecordContent", type = EntityGraph.EntityGraphType.LOAD)
  Page<ExecutionRecord> findCanonicalRecords(
      @Param("datasetId") String datasetId,
      @Param("executionId") String executionId,
      Pageable pageable
  );

  /**
   * Counts distinct records for the specified execution ID, excluding duplicate record IDs.
   *
   * @param executionId the execution identifier
   * @return the number of distinct records produced by the execution
   */
  @Query("""
    SELECT COUNT(r)
    FROM ExecutionRecord r
    JOIN (
        SELECT MIN(r2.id) AS id
        FROM ExecutionRecord r2
        WHERE r2.executionRun.executionId = :executionId
        GROUP BY r2.identifier.recordId
    ) sub ON r.id = sub.id
    """)
  long countCanonicalRecords(@Param("executionId") String executionId);

  /**
   * Finds duplicate executionRun records for a given dataset and executionRun name.
   * <p>
   * A record is considered duplicate if it shares the same recordId within the provided datasetId and executionName, and is not
   * the record with the smallest ID in the same group.
   *
   * @param datasetId the unique identifier for the dataset used to filter records.
   * @param executionName the name of the executionRun used to filter records.
   * @return a list of duplicate {@code ExecutionRecord} entities that match the specified datasetId and executionName criteria.
   */
  @Query("""
      SELECT r.identifier AS identifier
        FROM ExecutionRecord r
        WHERE r.executionRun.datasetId = :datasetId
          AND r.executionRun.executionName = :executionName
          AND r.id NOT IN (
              SELECT MIN(r2.id)
              FROM ExecutionRecord r2
              WHERE r2.executionRun.datasetId = :datasetId
                AND r2.executionRun.executionName = :executionName
              GROUP BY r2.identifier.recordId
          )
      """)
  @QueryHints(@QueryHint(name = HibernateHints.HINT_FETCH_SIZE, value = "100"))
  Stream<ExecutionRecordIdentifierProjection> findDuplicateRecords(
      @Param("datasetId") String datasetId,
      @Param("executionName") String executionName
  );

  /**
   * Counts the duplicate records in the database for a specific dataset and executionRun name.
   * <p>
   * A record is considered a duplicate if it shares the same dataset ID and executionRun name and is not the record with the
   * minimum ID for the same record ID.
   *
   * @param datasetId the identifier of the dataset to filter the records
   * @param executionName the name of the executionRun to filter the records
   * @return the count of duplicate records matching the given dataset ID and executionRun name
   */
  @Query("""
      SELECT COUNT(r)
      FROM ExecutionRecord r
      WHERE r.executionRun.datasetId = :datasetId
        AND r.executionRun.executionName = :executionName
        AND r.id NOT IN (
            SELECT MIN(r2.id)
            FROM ExecutionRecord r2
            WHERE r2.executionRun.datasetId = :datasetId
              AND r2.executionRun.executionName = :executionName
            GROUP BY r2.identifier.recordId
        )
      """)
  long countDuplicateRecords(@Param("datasetId") String datasetId, @Param("executionName") String executionName);

  /**
   * Counts the duplicate records in the database for a specific execution id.
   * <p>
   * A record is considered a duplicate if it shares the same execution id and is not the record with the minimum ID for the same
   * record ID.
   *
   * @param executionId the execution identifier
   * @return the count of duplicate records matching the given execution id
   */
  @Query("""
      SELECT COUNT(r)
      FROM ExecutionRecord r
      WHERE r.executionRun.executionId = :executionId
        AND r.id NOT IN (
            SELECT MIN(r2.id)
            FROM ExecutionRecord r2
            WHERE r2.executionRun.executionId = :executionId
            GROUP BY r2.identifier.recordId
        )
      """)
  long countDuplicateRecords(@Param("executionId") String executionId);

  /**
   * Retrieves an ExecutionRecord based on the provided dataset ID, record ID, and executionRun name.
   *
   * @param datasetId The ID of the dataset.
   * @param recordId The ID of the record within the dataset.
   * @param executionName The name of the executionRun.
   * @return The matching ExecutionRecord or null if no match is found.
   */
  @EntityGraph(attributePaths = "executionRecordContent", type = EntityGraph.EntityGraphType.LOAD)
  ExecutionRecord findByExecutionRun_DatasetIdAndIdentifier_RecordIdAndExecutionRun_ExecutionName(String datasetId,
      String recordId,
      String executionName);

  /**
   * Retrieves the first {@code ExecutionRecord} that matches the specified dataset ID, record ID, and any of the provided
   * executionRun names.
   * <p>
   * This is a convenience method for cases where the UI requests a record from e.g., HARVEST, and we don't know which harvest was
   * performed, therefore, we need to send the list of the two possible.
   *
   * @param datasetId the unique identifier of the dataset.
   * @param recordId the unique identifier of the record within the dataset.
   * @param executionNames a list of executionRun names to filter the records.
   * @return the first matching {@code ExecutionRecord} or {@code null} if no match is found.
   */
  @EntityGraph(attributePaths = "executionRecordContent", type = EntityGraph.EntityGraphType.LOAD)
  ExecutionRecord findFirstByExecutionRun_DatasetIdAndIdentifier_RecordIdAndExecutionRun_ExecutionNameIn(
      String datasetId, String recordId, List<String> executionNames);

  /**
   * Counts the number of ExecutionRecord entities matching the given dataset ID and executionRun name.
   *
   * @param datasetId The ID of the dataset.
   * @param executionName The set of executionRun names to filter the records by.
   * @return The count of ExecutionRecord entities matching the specified criteria.
   */
  long countByExecutionRun_DatasetIdAndExecutionRun_ExecutionName(String datasetId, String executionName);

  /**
   * Counts the number of entities matching the given execution ID
   *
   * @param executionId the execution identifier
   * @return the count of entities matching the specified criteria.
   */
  long countByExecutionRun_ExecutionId(String executionId);

  /**
   * Retrieves dataset statistics by grouping ExecutionRecord entities based on dataset IDs.
   *
   * @return A list of projections containing dataset IDs and their respective counts.
   */
  @Query("""
      SELECT r.executionRun.datasetId AS datasetId, COUNT(r) AS count
            FROM ExecutionRecord r GROUP BY r.executionRun.datasetId
      """)
  List<DatasetStatisticProjection> getDatasetStatistics();

  /**
   * Retrieves step statistics by grouping ExecutionRecord entities based on executionRun names.
   *
   * @return A list of projections containing step names and their respective counts.
   */
  @Query("""
      SELECT r.executionRun.executionName AS step, COUNT(r) AS count
            FROM ExecutionRecord r
            GROUP BY r.executionRun.executionName
      """)
  List<StepStatisticProjection> getStepStatistics();

  /**
   * Deletes all ExecutionRecord entities associated with the specified dataset ID.
   *
   * @param datasetId The ID of the dataset for which records will be deleted.
   */
  @Modifying
  @Query("""
      DELETE FROM ExecutionRecord r
      WHERE r.executionRun IN (SELECT run FROM ExecutionRun run WHERE run.datasetId = :datasetId)
      """)
  void removeByDatasetId(@Param("datasetId") String datasetId);

  /**
   * Projection interface representing dataset statistics.
   *
   * <p>Provides access to dataset ID and the associated count of executionRun records.
   * <p>Used in queries to get aggregated statistics for datasets.
   */
  interface DatasetStatisticProjection {

    String getDatasetId();

    long getCount();
  }

  /**
   * Projection interface representing step statistics.
   *
   * <p>Provides access to step names and the associated count of executionRun records.
   * <p>Used in queries to get aggregated statistics for steps.
   */
  interface StepStatisticProjection {

    String getStep();

    long getCount();
  }

  /**
   * Projection interface for exposing specific fields related to execution record.
   */
  interface ExecutionRecordIdentifierProjection {

    ExecutionRecordIdentifier getIdentifier();
  }

}
