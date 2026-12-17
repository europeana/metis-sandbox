package eu.europeana.metis.sandbox.config.batch;

import static eu.europeana.metis.sandbox.common.batch.BatchJobType.DATASET_ADMINISTRATION;

import eu.europeana.metis.sandbox.batch.dto.AbstractExecutionRecordDTO;
import eu.europeana.metis.sandbox.batch.dto.ExecutionRecordConverter;
import eu.europeana.metis.sandbox.batch.entity.ExecutionRecord;
import eu.europeana.metis.sandbox.batch.reader.DefaultRepositoryItemReader;
import eu.europeana.metis.sandbox.batch.repository.ExecutionRecordRepository;
import eu.europeana.metis.sandbox.batch.writer.ExecutionRecordDTOItemWriter;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.Step;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.infrastructure.item.data.RepositoryItemReader;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Copies canonical source records into the dataset administration execution for external validation.
 */
@Configuration
public class DatasetAdministrationJobConfig {

  private static final String STEP_NAME = "datasetAdministrationStep";
  private static final int CHUNK_SIZE = 100;

  @Bean
  Job datasetAdministrationBatchJob(JobRepository jobRepository, @Qualifier(STEP_NAME) Step datasetAdministrationStep) {
    return new JobBuilder(DATASET_ADMINISTRATION.name(), jobRepository)
        .start(datasetAdministrationStep)
        .build();
  }

  @Bean(STEP_NAME)
  Step datasetAdministrationStep(JobRepository jobRepository,
      @Qualifier("transactionManager") PlatformTransactionManager transactionManager,
      @Qualifier("datasetAdministrationRepositoryItemReader") RepositoryItemReader<ExecutionRecord> datasetAdministrationReader,
      ExecutionRecordDTOItemWriter executionRecordDTOItemWriter) {
    return new StepBuilder(STEP_NAME, jobRepository)
        .<ExecutionRecord, AbstractExecutionRecordDTO>chunk(CHUNK_SIZE)
        .transactionManager(transactionManager)
        .reader(datasetAdministrationReader)
        .processor(ExecutionRecordConverter::convertToExecutionRecordDTO)
        .writer(executionRecordDTOItemWriter)
        .build();
  }

  @Bean("datasetAdministrationRepositoryItemReader")
  @StepScope
  RepositoryItemReader<ExecutionRecord> datasetAdministrationRepositoryItemReader(
      ExecutionRecordRepository executionRecordRepository) {
    return new DefaultRepositoryItemReader(executionRecordRepository, CHUNK_SIZE);
  }
}
