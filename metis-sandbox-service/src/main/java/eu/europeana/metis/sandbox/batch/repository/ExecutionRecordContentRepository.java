package eu.europeana.metis.sandbox.batch.repository;

import eu.europeana.metis.sandbox.batch.entity.ExecutionRecordContent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/**
 * Stores dataset record content shared across executions.
 */
@Repository
public interface ExecutionRecordContentRepository extends JpaRepository<ExecutionRecordContent, Long> {

  /**
   * Deletes the dataset's XML after the referencing execution records have been removed.
   *
   * @param datasetId the dataset whose content should be removed
   */
  @Modifying
  @Query("DELETE FROM ExecutionRecordContent content WHERE content.datasetId = :datasetId")
  void removeByDatasetId(@Param("datasetId") String datasetId);
}
