package eu.europeana.metis.sandbox.service.engine;

import static eu.europeana.metis.sandbox.common.batch.ArgumentString.ARGUMENT_BATCH_JOB_SUBTYPE;
import static eu.europeana.metis.sandbox.common.batch.ArgumentString.ARGUMENT_DATASET_COUNTRY;
import static eu.europeana.metis.sandbox.common.batch.ArgumentString.ARGUMENT_DATASET_ID;
import static eu.europeana.metis.sandbox.common.batch.ArgumentString.ARGUMENT_DATASET_LANGUAGE;
import static eu.europeana.metis.sandbox.common.batch.ArgumentString.ARGUMENT_DATASET_NAME;
import static eu.europeana.metis.sandbox.common.batch.ArgumentString.ARGUMENT_HARVEST_PARAMETER_ID;
import static eu.europeana.metis.sandbox.common.batch.ArgumentString.ARGUMENT_SOURCE_EXECUTION_ID;
import static eu.europeana.metis.sandbox.common.batch.ArgumentString.ARGUMENT_STEP_SIZE;
import static eu.europeana.metis.sandbox.common.batch.ArgumentString.ARGUMENT_TARGET_EXECUTION_ID;
import static eu.europeana.metis.sandbox.common.batch.ArgumentString.ARGUMENT_XSLT_ID;
import static eu.europeana.metis.sandbox.common.batch.FullBatchJobType.DATASET_ADMINISTRATION;
import static eu.europeana.metis.sandbox.common.batch.FullBatchJobType.DEBIAS;
import static eu.europeana.metis.sandbox.common.batch.FullBatchJobType.ENRICH;
import static eu.europeana.metis.sandbox.common.batch.FullBatchJobType.HARVEST_FILE;
import static eu.europeana.metis.sandbox.common.batch.FullBatchJobType.HARVEST_OAI;
import static eu.europeana.metis.sandbox.common.batch.FullBatchJobType.INDEX_PREVIEW;
import static eu.europeana.metis.sandbox.common.batch.FullBatchJobType.MEDIA;
import static eu.europeana.metis.sandbox.common.batch.FullBatchJobType.NORMALIZE;
import static eu.europeana.metis.sandbox.common.batch.FullBatchJobType.TRANSFORM_EXTERNAL;
import static eu.europeana.metis.sandbox.common.batch.FullBatchJobType.TRANSFORM_INTERNAL;
import static eu.europeana.metis.sandbox.common.batch.FullBatchJobType.VALIDATE_EXTERNAL;
import static eu.europeana.metis.sandbox.common.batch.FullBatchJobType.VALIDATE_INTERNAL;
import static eu.europeana.metis.sandbox.repository.TransformXsltRepository.DEFAULT_DATASET_ID;
import static java.util.concurrent.TimeUnit.DAYS;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.apache.commons.lang3.StringUtils.isBlank;
import static org.awaitility.Awaitility.await;

import eu.europeana.metis.sandbox.batch.entity.ExecutionRun;
import eu.europeana.metis.sandbox.batch.repository.ExecutionRunRepository;
import eu.europeana.metis.sandbox.common.batch.BatchJobSubType;
import eu.europeana.metis.sandbox.common.batch.BatchJobType;
import eu.europeana.metis.sandbox.common.batch.FullBatchJobType;
import eu.europeana.metis.sandbox.common.batch.IndexBatchJobSubType;
import eu.europeana.metis.sandbox.common.batch.TransformationBatchJobSubType;
import eu.europeana.metis.sandbox.common.batch.ValidationBatchJobSubType;
import eu.europeana.metis.sandbox.common.task.input.IntermediateInputMetadataRequest;
import eu.europeana.metis.sandbox.common.task.input.SandboxTaskKey;
import eu.europeana.metis.sandbox.common.task.input.SandboxTaskRequest;
import eu.europeana.metis.sandbox.dto.DatasetMetadata;
import eu.europeana.metis.sandbox.dto.ExecutionMetadata;
import eu.europeana.metis.sandbox.dto.InputMetadata;
import eu.europeana.metis.sandbox.entity.TransformXsltEntity;
import eu.europeana.metis.sandbox.entity.XsltType;
import eu.europeana.metis.sandbox.repository.TransformXsltRepository;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.locks.Lock;
import java.util.function.Function;
import java.util.function.Supplier;
import lombok.extern.slf4j.Slf4j;
import org.awaitility.core.ConditionEvaluationListener;
import org.jetbrains.annotations.NotNull;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.JobInstance;
import org.springframework.batch.core.job.parameters.InvalidJobParametersException;
import org.springframework.batch.core.job.parameters.JobParameter;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.JobExecutionAlreadyRunningException;
import org.springframework.batch.core.launch.JobExecutionNotRunningException;
import org.springframework.batch.core.launch.JobInstanceAlreadyCompleteException;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.batch.core.launch.JobRestartException;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.integration.support.locks.DistributedLock;
import org.springframework.integration.support.locks.LockRegistry;
import org.springframework.stereotype.Service;

/**
 * Executes and manages batch jobs based on the provided metadata.
 *
 * <p>This class supports multiple job types and defines the execution
 * workflow for each using a map of job types to execution functions.
 * <p>The class delegates job execution to a job launcher and handles
 * asynchronous task management.
 */
@Slf4j
@Service
public class BatchJobExecutor {

  private static final int JOB_STATE_POLL_INTERVAL_SECONDS = 5;
  public static final int JOB_INSTANCE_RETRIEVAL_PAGE_SIZE = 100;
  private final List<? extends Job> jobs;
  private final JobOperator synchronousJobOperator;
  private final JobOperator engineJobOperator;
  private final LockRegistry<DistributedLock> lockRegistry;
  private final JobRepository jobRepository;
  private final TaskExecutor taskExecutor;
  private final TransformXsltRepository transformXsltRepository;
  private final ExecutionRunRepository executionRunRepository;

  private final EnumMap<FullBatchJobType, Function<ExecutionMetadataWithTargetId, JobExecution>> jobExecutorsByType;

  /**
   * Constructor.
   *
   * <p>Initializes the enum map with the execution function per job type.
   *
   * @param jobs list of jobs registered.
   * @param synchronousJobOperator the synchronous operator used to run UI-managed workflow steps
   * @param jobRepository job explorer for retrieving job execution information
   * @param taskExecutor task executor used for handling concurrent job executions
   * @param transformXsltRepository repository for managing and retrieving XSLT transformations
   * @param executionRunRepository the repository used to store execution runs
   * @param engineJobOperator the asynchronous operator used for Core-created tasks
   * @param lockRegistry the shared lock registry serializing submission of the same task
   */
  public BatchJobExecutor(List<? extends Job> jobs,
      @Qualifier("synchronousJobOperator") JobOperator synchronousJobOperator, JobRepository jobRepository,
      @Qualifier("pipelineTaskExecutor") TaskExecutor taskExecutor, TransformXsltRepository transformXsltRepository,
      ExecutionRunRepository executionRunRepository,
      @Qualifier("engineJobOperator") JobOperator engineJobOperator, LockRegistry<DistributedLock> lockRegistry) {
    this.jobs = List.copyOf(jobs);
    this.synchronousJobOperator = synchronousJobOperator;
    this.engineJobOperator = engineJobOperator;
    this.lockRegistry = lockRegistry;
    this.jobRepository = jobRepository;
    this.taskExecutor = taskExecutor;
    this.transformXsltRepository = transformXsltRepository;
    this.executionRunRepository = executionRunRepository;
    log.info("Registered batch workflow: {}", jobs.stream().map(Job::getName).toList());

    this.jobExecutorsByType = new EnumMap<>(FullBatchJobType.class);
    this.jobExecutorsByType.put(HARVEST_OAI, this::executeOaiHarvest);
    this.jobExecutorsByType.put(HARVEST_FILE, this::executeFileHarvest);
    this.jobExecutorsByType.put(TRANSFORM_EXTERNAL, this::executeTransformToEdmExternal);
    this.jobExecutorsByType.put(DATASET_ADMINISTRATION, this::executeDatasetAdministration);
    this.jobExecutorsByType.put(VALIDATE_EXTERNAL, this::executeValidateExternal);
    this.jobExecutorsByType.put(TRANSFORM_INTERNAL, this::executeTransformInternal);
    this.jobExecutorsByType.put(VALIDATE_INTERNAL, this::executeValidateInternal);
    this.jobExecutorsByType.put(NORMALIZE, this::executeNormalize);
    this.jobExecutorsByType.put(ENRICH, this::executeEnrich);
    this.jobExecutorsByType.put(MEDIA, this::executeMedia);
    this.jobExecutorsByType.put(INDEX_PREVIEW, this::executeIndexPreview);
    this.jobExecutorsByType.put(DEBIAS, this::executeDebias);
  }

  /**
   * Creates and persists a task before it is submitted for execution.
   *
   * @param sandboxTaskRequest the information required to create the task
   * @return the persisted execution run representing the created task
   */
  public ExecutionRun createTask(SandboxTaskRequest sandboxTaskRequest) {
    String sourceExecutionId =
        sandboxTaskRequest.getInputMetadataRequest() instanceof IntermediateInputMetadataRequest intermediateRequest
            ? intermediateRequest.sourceExecutionId()
            : null;
    String datasetId = sandboxTaskRequest.getParameters().get(SandboxTaskKey.ENGINE_DATASET_ID);
    String executionName = sandboxTaskRequest.getParameters().get(SandboxTaskKey.JOB_NAME);
    return saveExecutionRun(sourceExecutionId, UUID.randomUUID().toString(), datasetId, executionName);
  }

  /**
   * Executes a previously created task using its persisted execution identifier.
   * <p>
   * Repeated submissions acknowledge the existing Spring Batch execution, regardless of its status. Metadata is prepared only for
   * the first submission, under a shared task lock.
   *
   * @param executionId the identifier assigned when the task was created
   * @param datasetId the dataset identifier from the submission
   * @param sourceExecutionId the source execution identifier, or null for harvesting
   * @param fullBatchJobType the full batch job type
   * @param executionMetadataSupplier prepares metadata after the task has been validated and checked for prior submission
   */
  public void submitTask(String executionId, String datasetId, String sourceExecutionId, FullBatchJobType fullBatchJobType,
      Supplier<ExecutionMetadata> executionMetadataSupplier) {
    Objects.requireNonNull(executionId, "Execution ID is required");
    Lock submissionLock = lockRegistry.obtain("engineTask_" + executionId);
    submissionLock.lock();
    try {
      ExecutionRun executionRun = executionRunRepository.findByExecutionId(executionId);
      if (executionRun == null) {
        throw new IllegalArgumentException("No created task found for execution ID " + executionId);
      }
      if (!Objects.equals(datasetId, executionRun.getDatasetId())
          || !Objects.equals(sourceExecutionId, executionRun.getSourceExecutionId())
          || !fullBatchJobType.name().equals(executionRun.getExecutionName())) {
        throw new IllegalArgumentException("Submission does not match created task " + executionId);
      }
      if (findJobExecutionByParameter(executionId, fullBatchJobType) != null) {
        return;
      }
      ExecutionMetadata executionMetadata = executionMetadataSupplier.get();
      executeEngineManagedTask(executionMetadata, fullBatchJobType, executionId);
    } finally {
      submissionLock.unlock();
    }
  }

  /**
   * Executes a task asynchronously with the provided execution metadata.
   *
   * @param executionMetadata contains metadata required for task execution
   */
  public void executeWorkflow(ExecutionMetadata executionMetadata) {
    taskExecutor.execute(() -> executeTasks(executionMetadata));
  }

  /**
   * Executes the steps in a blocking manner using the provided execution metadata.
   *
   * <p>Blocks the current thread until all steps have been executed.
   *
   * @param executionMetadata the metadata containing the execution details and context
   */
  public void executeBlocking(ExecutionMetadata executionMetadata) {
    executeTasks(executionMetadata);
  }

  /**
   * Executes the debias workflow for the provided execution metadata.
   *
   * <p>This is a specialized execution where the debias start from a finished {@link FullBatchJobType#VALIDATE_INTERNAL}
   * execution.
   *
   * @param executionMetadata metadata related to the current execution process, including dataset and job-specific parameters.
   */
  public void executeDebiasWorkflow(ExecutionMetadata executionMetadata) {
    JobExecution validationExecution = findJobInstance(executionMetadata, FullBatchJobType.VALIDATE_INTERNAL).orElseThrow();
    InputMetadata inputMetadata = new InputMetadata(
        validationExecution.getJobParameters().getString(ARGUMENT_TARGET_EXECUTION_ID));
    ExecutionMetadata currentExecutionMetadata = ExecutionMetadata.builder()
                                                                  .datasetMetadata(executionMetadata.getDatasetMetadata())
                                                                  .inputMetadata(inputMetadata)
                                                                  .build();
    executeWorkflow(currentExecutionMetadata);
  }

  /**
   * Cancels the task associated with the specified execution identifier and batch job type.
   *
   * @param executionId the execution identifier
   * @param fullBatchJobType the full batch job type
   * @throws JobExecutionNotRunningException if the job execution is not currently running
   */
  public void cancelTask(String executionId, FullBatchJobType fullBatchJobType) throws JobExecutionNotRunningException {
    JobExecution jobExecution = findJobExecutionByParameter(executionId, fullBatchJobType);
    synchronousJobOperator.stop(jobExecution);
  }

  /**
   * Finds a job execution that matches the given execution identifier (found in the parameters of a job execution) and job type.
   *
   * @param executionId the target execution identifier
   * @param fullBatchJobType the job type used to filter job executions
   * @return the {@code JobExecution} that matches the given execution ID and job type, or {@code null} if no matching job
   * execution is found
   */
  public JobExecution findJobExecutionByParameter(String executionId, FullBatchJobType fullBatchJobType) {
    List<JobInstance> jobInstances = jobRepository.findJobInstances(fullBatchJobType.getBatchJobType().name());
    for (JobInstance jobInstance : jobInstances) {
      List<JobExecution> jobExecutions = jobRepository.getJobExecutions(jobInstance);
      for (JobExecution jobExecution : jobExecutions) {
        String targetExecutionId = jobExecution.getJobParameters().getString(ARGUMENT_TARGET_EXECUTION_ID);
        if (executionId.equals(targetExecutionId)) {
          return jobExecution;
        }
      }
    }
    return null;
  }

  private void executeTasks(ExecutionMetadata executionMetadata) {
    ExecutionMetadata currentMetadata = executionMetadata;
    for (FullBatchJobType fullBatchJobType : WorkflowHelper.getWorkflow(executionMetadata)) {
      String targetId = UUID.randomUUID().toString();
      saveExecutionRun(
          currentMetadata.getInputMetadata().getSourceExecutionId(),
          targetId,
          currentMetadata.getDatasetMetadata().getDatasetId(),
          fullBatchJobType.name());
      JobExecution jobExecution = executeWorkflowTask(currentMetadata, fullBatchJobType, targetId);
      waitForCompletion(jobExecution);

      if (jobExecution.getStatus() != BatchStatus.COMPLETED) {
        throw new IllegalStateException("Step failed: " + fullBatchJobType);
      }

      currentMetadata = ExecutionMetadata.builder()
                                         .datasetMetadata(executionMetadata.getDatasetMetadata())
                                         .inputMetadata(new InputMetadata(
                                             jobExecution.getJobParameters().getString(ARGUMENT_TARGET_EXECUTION_ID),
                                             currentMetadata.getInputMetadata()))
                                         .build();
    }
  }

  private JobExecution executeWorkflowTask(ExecutionMetadata executionMetadata, FullBatchJobType step, String targetExecutionId) {
    return executeTask(executionMetadata, step, targetExecutionId, false);
  }

  private void executeEngineManagedTask(ExecutionMetadata executionMetadata, FullBatchJobType step, String targetExecutionId) {
    executeTask(executionMetadata, step, targetExecutionId, true);
  }

  private JobExecution executeTask(ExecutionMetadata executionMetadata, FullBatchJobType step, String targetExecutionId,
      boolean engineManaged) {
    Function<ExecutionMetadataWithTargetId, JobExecution> executor = jobExecutorsByType.get(step);
    if (executor == null) {
      throw new IllegalStateException("No executor for step: " + step);
    }

    ExecutionMetadataWithTargetId metadataWithTargetId =
        new ExecutionMetadataWithTargetId(executionMetadata, targetExecutionId, engineManaged);

    return executor.apply(metadataWithTargetId);
  }

  private ExecutionRun saveExecutionRun(String sourceExecutionId, String targetExecutionId, String datasetId,
      String executionName) {
    ExecutionRun executionRun = new ExecutionRun();
    executionRun.setSourceExecutionId(sourceExecutionId);
    executionRun.setDatasetId(datasetId);
    executionRun.setExecutionId(targetExecutionId);
    executionRun.setExecutionName(executionName);

    return executionRunRepository.save(executionRun);
  }

  private Optional<JobExecution> findJobInstance(ExecutionMetadata executionMetadata, FullBatchJobType fullBatchJobType) {
    List<JobInstance> jobInstances = new ArrayList<>();
    int start = 0;
    int pageSize = JOB_INSTANCE_RETRIEVAL_PAGE_SIZE;
    List<JobInstance> page;

    do {
      page = jobRepository.getJobInstances(fullBatchJobType.getBatchJobType().name(), start, pageSize);
      jobInstances.addAll(page);
      start += pageSize;
    } while (!page.isEmpty());

    JobExecution matchingExecution = null;
    for (JobInstance jobInstance : jobInstances) {
      List<JobExecution> jobExecutions = jobRepository.getJobExecutions(jobInstance);
      for (JobExecution jobExecution : jobExecutions) {
        if (matches(jobExecution, executionMetadata, fullBatchJobType)) {
          matchingExecution = jobExecution;
        }
      }
    }
    return Optional.ofNullable(matchingExecution);
  }

  private boolean matches(JobExecution execution, ExecutionMetadata metadata, FullBatchJobType fullBatchJobType) {
    JobParameters jobParameters = execution.getJobParameters();
    String datasetId = jobParameters.getString(ARGUMENT_DATASET_ID);
    boolean datasetMatches = Objects.equals(datasetId, metadata.getDatasetMetadata().getDatasetId());

    if (!datasetMatches) {
      return false;
    }

    BatchJobSubType batchJobSubType = fullBatchJobType.getBatchJobSubType();
    String jobSubTypeString = jobParameters.getString(ARGUMENT_BATCH_JOB_SUBTYPE);
    final boolean isMatchingWithoutSubtype = batchJobSubType == null && isBlank(jobSubTypeString);
    final boolean isMatchingWithSubType = batchJobSubType != null && batchJobSubType.name().equals(jobSubTypeString);
    return isMatchingWithoutSubtype || isMatchingWithSubType;
  }

  private void waitForCompletion(JobExecution jobExecution) {
    try {
      await().atMost(1, DAYS)
             .pollInterval(JOB_STATE_POLL_INTERVAL_SECONDS, SECONDS)
             .conditionEvaluationListener((ConditionEvaluationListener<Object>) condition ->
                 log.info("Job Id: {}, status: {}, isRunning: {}", jobExecution.getId(), jobExecution.getStatus(),
                     jobExecution.isRunning()))
             .until(() -> !jobExecution.isRunning());
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private @NotNull JobExecution executeOaiHarvest(ExecutionMetadataWithTargetId executionMetadataWithTargetId) {
    InputMetadata inputMetadata = executionMetadataWithTargetId.executionMetadata().getInputMetadata();
    JobParameters stepParameters = new JobParametersBuilder()
        .addString(ARGUMENT_HARVEST_PARAMETER_ID, inputMetadata.getHarvestParametersEntity().getId().toString())
        .addString(ARGUMENT_STEP_SIZE, String.valueOf(inputMetadata.getHarvestParametersEntity().getStepSize()))
        .toJobParameters();

    return prepareAndRunJob(BatchJobType.HARVEST_OAI, executionMetadataWithTargetId, stepParameters);
  }

  private @NotNull JobExecution executeFileHarvest(ExecutionMetadataWithTargetId executionMetadataWithTargetId) {
    InputMetadata inputMetadata = executionMetadataWithTargetId.executionMetadata().getInputMetadata();
    JobParametersBuilder jobParametersBuilder = new JobParametersBuilder()
        .addString(ARGUMENT_HARVEST_PARAMETER_ID, inputMetadata.getHarvestParametersEntity().getId().toString())
        .addString(ARGUMENT_STEP_SIZE, String.valueOf(inputMetadata.getHarvestParametersEntity().getStepSize()));
    JobParameters stepParameters = jobParametersBuilder.toJobParameters();

    return prepareAndRunJob(BatchJobType.HARVEST_FILE, executionMetadataWithTargetId, stepParameters);
  }

  private @NotNull JobExecution executeValidateExternal(ExecutionMetadataWithTargetId executionMetadataWithTargetId) {
    JobParameters stepParameters = new JobParametersBuilder()
        .addString(ARGUMENT_BATCH_JOB_SUBTYPE, ValidationBatchJobSubType.EXTERNAL.name())
        .toJobParameters();

    return prepareAndRunJob(BatchJobType.VALIDATE, executionMetadataWithTargetId, stepParameters);
  }

  private @NotNull JobExecution executeTransformInternal(ExecutionMetadataWithTargetId executionMetadataWithTargetId) {
    DatasetMetadata datasetMetadata = executionMetadataWithTargetId.executionMetadata().getDatasetMetadata();
    Integer transformXsltId = transformXsltRepository.findByDatasetIdAndType(datasetMetadata.getDatasetId(), XsltType.INTERNAL)
                                                     .or(() -> transformXsltRepository.findByDatasetIdAndType(DEFAULT_DATASET_ID,
                                                         XsltType.DEFAULT))
                                                     .map(TransformXsltEntity::getId)
                                                     .orElseThrow();
    JobParameters stepParameters = new JobParametersBuilder()
        .addString(ARGUMENT_BATCH_JOB_SUBTYPE, TransformationBatchJobSubType.INTERNAL.name())
        .addString(ARGUMENT_DATASET_NAME, datasetMetadata.getDatasetName())
        .addString(ARGUMENT_DATASET_COUNTRY, datasetMetadata.getCountry().xmlValue())
        .addString(ARGUMENT_DATASET_LANGUAGE, datasetMetadata.getLanguage().name().toLowerCase(Locale.US))
        .addJobParameter(ARGUMENT_XSLT_ID, transformXsltId, Integer.class)
        .toJobParameters();

    return prepareAndRunJob(BatchJobType.TRANSFORM, executionMetadataWithTargetId, stepParameters);
  }

  private @NotNull JobExecution executeTransformToEdmExternal(ExecutionMetadataWithTargetId executionMetadataWithTargetId) {
    ExecutionMetadata executionMetadata = executionMetadataWithTargetId.executionMetadata();
    Integer transformXsltId = executionMetadata.getInputMetadata().getTransformXsltEntity().getId();
    DatasetMetadata datasetMetadata = executionMetadata.getDatasetMetadata();

    JobParameters stepParameters = new JobParametersBuilder()
        .addString(ARGUMENT_BATCH_JOB_SUBTYPE, TransformationBatchJobSubType.EXTERNAL.name())
        .addString(ARGUMENT_DATASET_NAME, datasetMetadata.getDatasetName())
        .addString(ARGUMENT_DATASET_COUNTRY, datasetMetadata.getCountry().xmlValue())
        .addString(ARGUMENT_DATASET_LANGUAGE, datasetMetadata.getLanguage().name().toLowerCase(Locale.US))
        .addJobParameter(ARGUMENT_XSLT_ID, transformXsltId, Integer.class)
        .toJobParameters();

    return prepareAndRunJob(BatchJobType.TRANSFORM, executionMetadataWithTargetId, stepParameters);
  }

  private @NotNull JobExecution executeValidateInternal(ExecutionMetadataWithTargetId executionMetadataWithTargetId) {
    JobParameters stepParameters = new JobParametersBuilder()
        .addString(ARGUMENT_BATCH_JOB_SUBTYPE, ValidationBatchJobSubType.INTERNAL.name())
        .toJobParameters();

    return prepareAndRunJob(BatchJobType.VALIDATE, executionMetadataWithTargetId, stepParameters);
  }

  private @NotNull JobExecution executeDatasetAdministration(ExecutionMetadataWithTargetId executionMetadataWithTargetId) {
    return prepareAndRunJob(BatchJobType.DATASET_ADMINISTRATION, executionMetadataWithTargetId);
  }

  private @NotNull JobExecution executeNormalize(ExecutionMetadataWithTargetId executionMetadataWithTargetId) {
    return prepareAndRunJob(BatchJobType.NORMALIZE, executionMetadataWithTargetId);
  }

  private @NotNull JobExecution executeEnrich(ExecutionMetadataWithTargetId executionMetadataWithTargetId) {
    return prepareAndRunJob(BatchJobType.ENRICH, executionMetadataWithTargetId);
  }

  private @NotNull JobExecution executeMedia(ExecutionMetadataWithTargetId executionMetadataWithTargetId) {
    return prepareAndRunJob(BatchJobType.MEDIA, executionMetadataWithTargetId);
  }

  private @NotNull JobExecution executeIndexPreview(ExecutionMetadataWithTargetId executionMetadataWithTargetId) {
    JobParameters stepParameters = new JobParametersBuilder()
        .addString(ARGUMENT_BATCH_JOB_SUBTYPE, IndexBatchJobSubType.PREVIEW.name())
        .toJobParameters();
    return prepareAndRunJob(BatchJobType.INDEX, executionMetadataWithTargetId, stepParameters);
  }

  private @NotNull JobExecution executeDebias(ExecutionMetadataWithTargetId executionMetadataWithTargetId) {
    return prepareAndRunJob(BatchJobType.DEBIAS, executionMetadataWithTargetId);
  }

  private JobExecution prepareAndRunJob(BatchJobType batchJobType, ExecutionMetadataWithTargetId executionMetadataWithTargetId) {
    return prepareAndRunJob(batchJobType, executionMetadataWithTargetId, new JobParameters());
  }

  private JobExecution prepareAndRunJob(BatchJobType batchJobType, ExecutionMetadataWithTargetId executionMetadataWithTargetId,
      JobParameters jobParameters) {
    Job job = findJobByName(batchJobType);
    JobParameters defaultJobParameters = getDefaultJobParameters(executionMetadataWithTargetId);
    JobParameters finalJobParameters = new JobParametersBuilder(defaultJobParameters)
        .addJobParameters(jobParameters)
        .toJobParameters();

    JobParametersBuilder executionParametersBuilder = new JobParametersBuilder();
    for (JobParameter<?> jobParameter : finalJobParameters) {
      addExecutionJobParameter(executionParametersBuilder, jobParameter);
    }
    JobOperator executionJobOperator = executionMetadataWithTargetId.engineManaged() ? engineJobOperator
        : synchronousJobOperator;
    return runJob(job, executionParametersBuilder.toJobParameters(), executionJobOperator);
  }

  private Job findJobByName(BatchJobType batchJobType) {
    return jobs.stream()
               .filter(job -> job.getName().equals(batchJobType.name()))
               .findFirst()
               .orElseThrow(() -> new IllegalArgumentException("No job found with name: " + batchJobType.name()));
  }

  private static @NotNull JobParameters getDefaultJobParameters(DatasetMetadata datasetMetadata, String targetExecutionId) {
    return new JobParametersBuilder()
        .addString(ARGUMENT_TARGET_EXECUTION_ID, targetExecutionId)
        .addString(ARGUMENT_DATASET_ID, datasetMetadata.getDatasetId())
        .toJobParameters();
  }

  private static @NotNull JobParameters getDefaultJobParameters(ExecutionMetadataWithTargetId executionMetadataWithTargetId) {
    ExecutionMetadata executionMetadata = executionMetadataWithTargetId.executionMetadata();
    DatasetMetadata datasetMetadata = executionMetadata.getDatasetMetadata();
    InputMetadata inputMetadata = executionMetadata.getInputMetadata();
    JobParameters defaultJobParameters = getDefaultJobParameters(datasetMetadata, executionMetadataWithTargetId.targetUUId());
    if (isBlank(inputMetadata.getSourceExecutionId())) {
      return defaultJobParameters;
    }
    return new JobParametersBuilder(defaultJobParameters)
        .addString(ARGUMENT_SOURCE_EXECUTION_ID, inputMetadata.getSourceExecutionId())
        .toJobParameters();
  }


  private static <T> void addExecutionJobParameter(JobParametersBuilder jobParametersBuilder, JobParameter<T> jobParameter) {
    jobParametersBuilder.addJobParameter(jobParameter.name(), jobParameter.value(), jobParameter.type(),
        ARGUMENT_TARGET_EXECUTION_ID.equals(jobParameter.name()));
  }

  private @NotNull JobExecution runJob(Job oaiHarvestJob, JobParameters jobParameters, JobOperator executionJobOperator) {
    JobExecution jobExecution;
    try {
      jobExecution = executionJobOperator.start(oaiHarvestJob, jobParameters);
    } catch (JobExecutionAlreadyRunningException | JobRestartException | JobInstanceAlreadyCompleteException |
             InvalidJobParametersException e) {
      throw new IllegalStateException(e);
    }
    return jobExecution;
  }

  private record ExecutionMetadataWithTargetId(ExecutionMetadata executionMetadata, String targetUUId, boolean engineManaged) {

  }
}
