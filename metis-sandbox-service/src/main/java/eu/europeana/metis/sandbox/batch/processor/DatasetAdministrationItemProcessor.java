package eu.europeana.metis.sandbox.batch.processor;

import static eu.europeana.metis.sandbox.batch.dto.SuccessExecutionRecordDTO.createCopyIdentifiersValidated;

import eu.europeana.metis.sandbox.batch.dto.AbstractExecutionRecordDTO;
import eu.europeana.metis.sandbox.batch.dto.JobMetadataDTO;
import eu.europeana.metis.sandbox.batch.dto.SuccessExecutionRecordDTO;
import eu.europeana.metis.sandbox.service.workflow.DatasetAdministrationService;
import eu.europeana.metis.transformation.service.EuropeanaGeneratedIdsMap;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.stereotype.Component;
import org.springframework.util.function.ThrowingFunction;

/**
 * Processor responsible for dataset administration.
 */
@StepScope
@Component("datasetAdministrationItemProcessor")
public class DatasetAdministrationItemProcessor extends AbstractExecutionRecordMetisItemProcessor {

  private final DatasetAdministrationService datasetAdministrationService;

  /**
   * Constructor with service parameter.
   *
   * @param datasetAdministrationService The service responsible for generating record identifiers.
   */
  public DatasetAdministrationItemProcessor(DatasetAdministrationService datasetAdministrationService) {
    this.datasetAdministrationService = datasetAdministrationService;
  }

  @Override
  public ThrowingFunction<JobMetadataDTO, AbstractExecutionRecordDTO> getProcessRecordFunction() {
    return jobMetadataDTO -> {
      SuccessExecutionRecordDTO originSuccessExecutionRecordDTO = jobMetadataDTO.getSuccessExecutionRecordDTO();
      EuropeanaGeneratedIdsMap europeanaGeneratedIdsMap = datasetAdministrationService.generateRecordIdentifiers(
          originSuccessExecutionRecordDTO.getRecordData(), originSuccessExecutionRecordDTO.getDatasetId());

      return createCopyIdentifiersValidated(
          originSuccessExecutionRecordDTO,
          jobMetadataDTO.getTargetExecutionId(),
          jobMetadataDTO.getTargetExecutionName(),
          builder -> builder.recordData(originSuccessExecutionRecordDTO.getRecordData())
                            .sourceRecordId(europeanaGeneratedIdsMap.getSourceProvidedChoAbout())
                            .recordId(europeanaGeneratedIdsMap.getEuropeanaGeneratedId()));
    };
  }
}
