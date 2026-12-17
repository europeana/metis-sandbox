package eu.europeana.metis.sandbox.service.record;

import eu.europeana.metis.sandbox.batch.repository.ExecutionRecordContentRepository;
import eu.europeana.metis.sandbox.batch.repository.ExecutionRecordErrorRepository;
import eu.europeana.metis.sandbox.batch.repository.ExecutionRecordExternalIdentifierRepository;
import eu.europeana.metis.sandbox.batch.repository.ExecutionRecordRepository;
import eu.europeana.metis.sandbox.batch.repository.ExecutionRecordTierContextRepository;
import eu.europeana.metis.sandbox.batch.repository.ExecutionRecordWarningRepository;
import eu.europeana.metis.sandbox.batch.repository.ExecutionRunRepository;
import lombok.AllArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Service class responsible for cleaning execution records and associated entities.
 */
@AllArgsConstructor
@Service
public class ExecutionRecordCleaner {

  private final ExecutionRecordContentRepository executionRecordContentRepository;
  private final ExecutionRecordRepository executionRecordRepository;
  private final ExecutionRecordWarningRepository executionRecordWarningRepository;
  private final ExecutionRecordErrorRepository executionRecordErrorRepository;
  private final ExecutionRecordExternalIdentifierRepository executionRecordExternalIdentifierRepository;
  private final ExecutionRecordTierContextRepository executionRecordTierContextRepository;
  private final ExecutionRunRepository executionRunRepository;

  /**
   * Removes all execution records, associated entities and runs for the specified dataset ID.
   *
   * @param datasetId the ID of the dataset whose associated records are to be removed.
   */
  @Transactional
  public void remove(String datasetId) {
    executionRecordWarningRepository.removeByExecutionRecord_ExecutionRun_DatasetId(datasetId);
    executionRecordRepository.removeByExecutionRun_DatasetId(datasetId);
    executionRecordContentRepository.removeByDatasetId(datasetId);
    executionRecordErrorRepository.removeByExecutionRun_DatasetId(datasetId);
    executionRecordExternalIdentifierRepository.removeByExecutionRun_DatasetId(datasetId);
    executionRecordTierContextRepository.removeByExecutionRun_DatasetId(datasetId);
    executionRunRepository.removeByDatasetId(datasetId);
  }
}
