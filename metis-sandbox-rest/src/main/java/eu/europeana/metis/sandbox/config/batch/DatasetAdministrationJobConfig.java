package eu.europeana.metis.sandbox.config.batch;

import static eu.europeana.metis.sandbox.common.batch.BatchJobType.DATASET_ADMINISTRATION;

import eu.europeana.metis.sandbox.common.batch.BatchJobType;
import eu.europeana.metis.sandbox.batch.dto.AbstractExecutionRecordDTO;
import eu.europeana.metis.sandbox.batch.entity.ExecutionRecord;
import eu.europeana.metis.sandbox.batch.reader.DefaultRepositoryItemReader;
import eu.europeana.metis.sandbox.batch.repository.ExecutionRecordRepository;
import java.util.concurrent.Future;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.step.Step;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.integration.async.AsyncItemProcessor;
import org.springframework.batch.infrastructure.item.ItemProcessor;
import org.springframework.batch.infrastructure.item.ItemWriter;
import org.springframework.batch.infrastructure.item.data.RepositoryItemReader;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.TaskExecutor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Configuration class for the dataset administration job, responsible for defining the batch job, its step, and components.
 */
@Slf4j
@Configuration
public class DatasetAdministrationJobConfig {

  public static final BatchJobType BATCH_JOB = DATASET_ADMINISTRATION;
  public static final String STEP_NAME = "datasetAdministrationStep";
  private final WorkflowConfigurationProperties.ParallelizeConfig parallelizeConfig;

  DatasetAdministrationJobConfig(WorkflowConfigurationProperties workflowConfigurationProperties) {
    parallelizeConfig = workflowConfigurationProperties.workflow().get(BATCH_JOB);
    log.info("Chunk size: {}, Parallelization size: {}", parallelizeConfig.chunkSize(),
        parallelizeConfig.parallelizeSize());
  }

  @Bean
  Job datasetAdministrationBatchJob(JobRepository jobRepository, @Qualifier(STEP_NAME) Step datasetAdministrationStep) {
    return new JobBuilder(BATCH_JOB.name(), jobRepository)
        .start(datasetAdministrationStep)
        .build();
  }

  @Bean(STEP_NAME)
  Step datasetAdministrationStep(JobRepository jobRepository,
      @Qualifier("transactionManager") PlatformTransactionManager transactionManager,
      @Qualifier("datasetAdministrationRepositoryItemReader")
      RepositoryItemReader<ExecutionRecord> datasetAdministrationRepositoryItemReader,
      @Qualifier("datasetAdministrationAsyncItemProcessor")
      ItemProcessor<ExecutionRecord, Future<AbstractExecutionRecordDTO>> datasetAdministrationAsyncItemProcessor,
      ItemWriter<Future<AbstractExecutionRecordDTO>> executionRecordDTOAsyncItemWriter) {
    return new StepBuilder(STEP_NAME, jobRepository)
        .<ExecutionRecord, Future<AbstractExecutionRecordDTO>>chunk(parallelizeConfig.chunkSize())
        .transactionManager(transactionManager)
        .reader(datasetAdministrationRepositoryItemReader)
        .processor(datasetAdministrationAsyncItemProcessor)
        .writer(executionRecordDTOAsyncItemWriter)
        .build();
  }

  @Bean("datasetAdministrationRepositoryItemReader")
  @StepScope
  RepositoryItemReader<ExecutionRecord> datasetAdministrationRepositoryItemReader(
      ExecutionRecordRepository executionRecordRepository) {
    return new DefaultRepositoryItemReader(executionRecordRepository, parallelizeConfig.chunkSize());
  }

  @Bean("datasetAdministrationAsyncItemProcessor")
  ItemProcessor<ExecutionRecord, Future<AbstractExecutionRecordDTO>> datasetAdministrationAsyncItemProcessor(
      @Qualifier("datasetAdministrationItemProcessor")
      ItemProcessor<ExecutionRecord, AbstractExecutionRecordDTO> datasetAdministrationItemProcessor,
      @Qualifier("datasetAdministrationStepAsyncTaskExecutor")
      TaskExecutor datasetAdministrationStepAsyncTaskExecutor) {
    AsyncItemProcessor<ExecutionRecord, AbstractExecutionRecordDTO> asyncItemProcessor
        = new AsyncItemProcessor<>(datasetAdministrationItemProcessor);
    asyncItemProcessor.setTaskExecutor(datasetAdministrationStepAsyncTaskExecutor);
    return asyncItemProcessor;
  }

  @Bean
  TaskExecutor datasetAdministrationStepAsyncTaskExecutor() {
    ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
    executor.setThreadNamePrefix(BATCH_JOB.name() + "-");
    executor.setCorePoolSize(parallelizeConfig.parallelizeSize());
    executor.setMaxPoolSize(parallelizeConfig.parallelizeSize());
    executor.initialize();
    return executor;
  }
}
