package eu.europeana.metis.sandbox.batch.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import eu.europeana.indexing.tiers.model.MediaTier;
import eu.europeana.indexing.tiers.model.MetadataTier;
import eu.europeana.indexing.tiers.model.TierResults;
import eu.europeana.indexing.utils.LicenseType;
import eu.europeana.metis.sandbox.batch.dto.ExceptionInfoDTO;
import eu.europeana.metis.sandbox.batch.dto.ExecutionRecordConverter;
import eu.europeana.metis.sandbox.batch.dto.FailExecutionRecordDTO;
import eu.europeana.metis.sandbox.batch.dto.SuccessExecutionRecordDTO;
import eu.europeana.metis.sandbox.batch.entity.ExecutionRecord;
import eu.europeana.metis.sandbox.batch.entity.ExecutionRecordContent;
import eu.europeana.metis.sandbox.batch.entity.ExecutionRecordError;
import eu.europeana.metis.sandbox.batch.entity.ExecutionRecordIdentifier;
import eu.europeana.metis.sandbox.batch.entity.ExecutionRecordTierContext;
import eu.europeana.metis.sandbox.batch.entity.ExecutionRecordWarning;
import eu.europeana.metis.sandbox.batch.entity.ExecutionRun;
import eu.europeana.metis.sandbox.common.batch.FullBatchJobType;
import jakarta.validation.ConstraintViolationException;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

class ExecutionRecordConverterTest {

  @ParameterizedTest
  @EnumSource(value = FullBatchJobType.class,
      names = {"DATASET_ADMINISTRATION", "VALIDATE_EXTERNAL", "VALIDATE_INTERNAL", "DEBIAS"})
  void unchangedXmlKeepsContentReferenceAcrossExecutions(FullBatchJobType jobType) {
    SuccessExecutionRecordDTO sourceRecord = sourceRecordWithContent(7L);
    SuccessExecutionRecordDTO targetRecord = SuccessExecutionRecordDTO.createCopyIdentifiersValidated(
        sourceRecord, "targetExecutionId", jobType.name(), builder -> builder.recordData(sourceRecord.getRecordData()));

    assertEquals(7L, targetRecord.getExecutionRecordContentId());
    assertEquals(sourceRecord.getRecordData(), targetRecord.getRecordData());
    assertEquals("targetExecutionId", targetRecord.getExecutionId());
  }

  @ParameterizedTest
  @ValueSource(longs = {0L, -1L})
  void rejectsNonPositiveContentId(long executionRecordContentId) {
    assertThrows(ConstraintViolationException.class, () -> sourceRecordWithContent(executionRecordContentId));
  }

  @Test
  void validationRequiresPersistedContent() {
    SuccessExecutionRecordDTO sourceRecord = sourceRecordWithContent(null);
    assertThrows(IllegalArgumentException.class, () -> SuccessExecutionRecordDTO.createCopyIdentifiersValidated(
        sourceRecord, "targetExecutionId", FullBatchJobType.VALIDATE_EXTERNAL.name(),
        builder -> builder.recordData(sourceRecord.getRecordData())));
  }

  @ParameterizedTest
  @EnumSource(value = FullBatchJobType.class, names = {"VALIDATE_EXTERNAL", "VALIDATE_INTERNAL"})
  void validationCannotReuseContentWithDifferentXml(FullBatchJobType validationJobType) {
    SuccessExecutionRecordDTO sourceRecord = sourceRecordWithContent(7L);
    assertThrows(IllegalArgumentException.class, () -> SuccessExecutionRecordDTO.createCopyIdentifiersValidated(
        sourceRecord, "targetExecutionId", validationJobType.name(),
        builder -> builder.recordData("changedRecordData")));
  }

  @Test
  void transformationCreatesNewContentEvenWhenXmlIsUnchanged() {
    SuccessExecutionRecordDTO sourceRecord = sourceRecordWithContent(7L);
    SuccessExecutionRecordDTO transformedRecord = SuccessExecutionRecordDTO.createCopyIdentifiersValidated(
        sourceRecord, "targetExecutionId", FullBatchJobType.TRANSFORM_INTERNAL.name(),
        builder -> builder.recordData(sourceRecord.getRecordData()));

    assertNull(transformedRecord.getExecutionRecordContentId());
  }

  private SuccessExecutionRecordDTO sourceRecordWithContent(Long executionRecordContentId) {
    return SuccessExecutionRecordDTO.createValidated(builder -> builder
        .datasetId("datasetId")
        .executionId("sourceExecutionId")
        .executionName("sourceExecutionName")
        .externalRecordId("externalRecordId")
        .sourceRecordId("sourceRecordId")
        .recordId("recordId")
        .recordData("recordData")
        .executionRecordContentId(executionRecordContentId));
  }

  @Test
  void convertToExecutionRecordDTO() {
    ExecutionRun executionRun = new ExecutionRun();
    executionRun.setDatasetId("datasetId");
    executionRun.setExecutionId("executionId");
    executionRun.setExecutionName("executionName");

    ExecutionRecord executionRecord = new ExecutionRecord();
    executionRecord.setExecutionRun(executionRun);

    ExecutionRecordIdentifier executionRecordIdentifier = new ExecutionRecordIdentifier();
    executionRecordIdentifier.setExternalRecordId("externalRecordId");
    executionRecordIdentifier.setSourceRecordId("sourceRecordId");
    executionRecordIdentifier.setRecordId("recordId");
    executionRecord.setIdentifier(executionRecordIdentifier);

    ExecutionRecordContent executionRecordContent = mock(ExecutionRecordContent.class);
    when(executionRecordContent.getId()).thenReturn(7L);
    when(executionRecordContent.getRecordData()).thenReturn("recordData");
    executionRecord.setExecutionRecordContent(executionRecordContent);
    ExecutionRecordWarning executionRecordWarning = new ExecutionRecordWarning();
    executionRecordWarning.setMessage("message");
    executionRecordWarning.setException("exception");
    executionRecord.setExecutionRecordWarning(List.of(executionRecordWarning));

    SuccessExecutionRecordDTO successExecutionRecordDTO = ExecutionRecordConverter.convertToExecutionRecordDTO(
        executionRecord);

    assertEquals(executionRecord.getExecutionRun().getDatasetId(), successExecutionRecordDTO.getDatasetId());
    assertEquals(executionRecord.getExecutionRun().getExecutionId(), successExecutionRecordDTO.getExecutionId());
    assertEquals(executionRecord.getExecutionRun().getExecutionName(), successExecutionRecordDTO.getExecutionName());
    assertEquals(executionRecord.getIdentifier().getExternalRecordId(), successExecutionRecordDTO.getExternalRecordId());
    assertEquals(executionRecord.getIdentifier().getSourceRecordId(), successExecutionRecordDTO.getSourceRecordId());
    assertEquals(executionRecord.getIdentifier().getRecordId(), successExecutionRecordDTO.getRecordId());
    assertEquals(7L, successExecutionRecordDTO.getExecutionRecordContentId());
    assertEquals(executionRecord.getRecordData(), successExecutionRecordDTO.getRecordData());
    Set<String> entityWarningSet = executionRecord.getExecutionRecordWarning().stream()
                                                  .map(w -> w.getMessage() + "-" + w.getException())
                                                  .collect(Collectors.toSet());

    Set<String> dtoWarningSet = successExecutionRecordDTO.getExceptionWarnings().stream()
                                                         .map(d -> d.getMessage() + "-" + d.getStackTrace())
                                                         .collect(Collectors.toSet());
    assertEquals(entityWarningSet, dtoWarningSet, "Warning sets do not match");
    assertNull(successExecutionRecordDTO.getTierResults());
  }

  @Test
  void convertToExecutionRecord() {
    IllegalArgumentException illegalArgumentException = new IllegalArgumentException("warning");
    SuccessExecutionRecordDTO successExecutionRecordDTO = SuccessExecutionRecordDTO.createValidated(b -> b
        .datasetId("datasetId")
        .externalRecordId("externalRecordId")
        .sourceRecordId("sourceRecordId")
        .recordId("recordId")
        .executionId("executionId")
        .executionName("executionName")
        .recordData("recordData")
        .exceptionWarnings(Set.of(ExceptionInfoDTO.from(illegalArgumentException)))
    );
    ExecutionRun executionRun = new ExecutionRun();
    executionRun.setDatasetId("datasetId");
    executionRun.setExecutionId("executionId");
    executionRun.setExecutionName("executionName");

    ExecutionRecordContent executionRecordContent = new ExecutionRecordContent(executionRun.getDatasetId(), successExecutionRecordDTO.getRecordData());
    ExecutionRecord executionRecord = ExecutionRecordConverter.convertToExecutionRecord(successExecutionRecordDTO, executionRun,
        executionRecordContent);

    assertNotNull(executionRecord);
    assertEquals(successExecutionRecordDTO.getDatasetId(), executionRecord.getExecutionRun().getDatasetId());
    assertEquals(successExecutionRecordDTO.getExecutionId(), executionRecord.getExecutionRun().getExecutionId());
    assertEquals(successExecutionRecordDTO.getExecutionName(), executionRecord.getExecutionRun().getExecutionName());
    assertEquals(successExecutionRecordDTO.getExternalRecordId(), executionRecord.getIdentifier().getExternalRecordId());
    assertEquals(successExecutionRecordDTO.getSourceRecordId(), executionRecord.getIdentifier().getSourceRecordId());
    assertEquals(successExecutionRecordDTO.getRecordId(), executionRecord.getIdentifier().getRecordId());
    assertEquals(successExecutionRecordDTO.getRecordData(), executionRecord.getRecordData());
    assertEquals(1, executionRecord.getExecutionRecordWarning().size());
    ExecutionRecordWarning executionRecordWarning = executionRecord.getExecutionRecordWarning().getFirst();
    assertTrue(executionRecordWarning.getMessage().contains("warning"));
    assertTrue(executionRecordWarning.getException().contains("IllegalArgumentException"));
  }

  @Test
  void convertToExecutionRecordTierContext() {
    TierResults mockTierResults = mock(TierResults.class);
    when(mockTierResults.getMediaTier()).thenReturn(MediaTier.T0);
    when(mockTierResults.getMetadataTier()).thenReturn(MetadataTier.T0);
    when(mockTierResults.getLicenseType()).thenReturn(LicenseType.OPEN);
    when(mockTierResults.getContentTierBeforeLicenseCorrection()).thenReturn(MediaTier.T1);
    when(mockTierResults.getMetadataTierContextualClasses()).thenReturn(MetadataTier.TA);
    when(mockTierResults.getMetadataTierLanguage()).thenReturn(MetadataTier.TB);
    when(mockTierResults.getMetadataTierEnablingElements()).thenReturn(MetadataTier.TC);

    SuccessExecutionRecordDTO successExecutionRecordDTO = SuccessExecutionRecordDTO.createValidated(b -> b
        .datasetId("datasetId")
        .externalRecordId("externalRecordId")
        .sourceRecordId("sourceRecordId")
        .recordId("recordId")
        .executionId("executionId")
        .executionName("executionName")
        .recordData("recordData")
        .tierResults(mockTierResults)
    );
    ExecutionRun executionRun = new ExecutionRun();
    executionRun.setDatasetId("datasetId");
    executionRun.setExecutionId("executionId");
    executionRun.setExecutionName("executionName");

    Optional<ExecutionRecordTierContext> executionRecordTierContextOptional =
        ExecutionRecordConverter.convertToExecutionRecordTierContext(successExecutionRecordDTO, executionRun);
    assertTrue(executionRecordTierContextOptional.isPresent());
    ExecutionRecordTierContext executionRecordTierContext = executionRecordTierContextOptional.get();
    assertEquals(mockTierResults.getMediaTier().toString(), executionRecordTierContext.getContentTier());
    assertEquals(mockTierResults.getMetadataTier().toString(), executionRecordTierContext.getMetadataTier());
    assertEquals(mockTierResults.getLicenseType().toString(), executionRecordTierContext.getLicense());
    assertEquals(mockTierResults.getContentTierBeforeLicenseCorrection().toString(),
        executionRecordTierContext.getContentTierBeforeLicenseCorrection());
    assertEquals(mockTierResults.getMetadataTierContextualClasses().toString(),
        executionRecordTierContext.getMetadataTierContextualClasses());
    assertEquals(mockTierResults.getMetadataTierLanguage().toString(), executionRecordTierContext.getMetadataTierLanguage());
    assertEquals(mockTierResults.getMetadataTierEnablingElements().toString(),
        executionRecordTierContext.getMetadataTierEnablingElements());
  }

  @Test
  void convertToExecutionRecordTierContext_ReturnEmptyIfNoTiers() {
    SuccessExecutionRecordDTO successExecutionRecordDTO = SuccessExecutionRecordDTO.createValidated(b -> b
        .datasetId("datasetId")
        .executionId("executionId")
        .executionName("executionName")
        .externalRecordId("externalRecordId")
        .sourceRecordId("sourceRecordId")
        .recordId("recordId")
        .recordData("recordData")
    );
    ExecutionRun executionRun = new ExecutionRun();
    executionRun.setDatasetId("datasetId");
    executionRun.setExecutionId("executionId");
    executionRun.setExecutionName("executionName");

    Optional<ExecutionRecordTierContext> executionRecordTierContext = ExecutionRecordConverter.convertToExecutionRecordTierContext(
        successExecutionRecordDTO, executionRun);
    assertTrue(executionRecordTierContext.isEmpty());
  }

  @Test
  void converterToExecutionRecordError() {
    IllegalArgumentException illegalArgumentException = new IllegalArgumentException("illegalArgumentMessage");
    FailExecutionRecordDTO failExecutionRecordDTO = FailExecutionRecordDTO.createValidated(b -> b
        .datasetId("datasetId")
        .executionId("executionId")
        .executionName("executionName")
        .externalRecordId("externalRecordId")
        .sourceRecordId("sourceRecordId")
        .recordId("recordId")
        .exceptionInfoDTO(ExceptionInfoDTO.from(illegalArgumentException))
    );
    ExecutionRun executionRun = new ExecutionRun();
    executionRun.setDatasetId("datasetId");
    executionRun.setExecutionId("executionId");
    executionRun.setExecutionName("executionName");

    ExecutionRecordError executionRecordError = ExecutionRecordConverter.converterToExecutionRecordError(
        failExecutionRecordDTO, executionRun);

    assertNotNull(executionRecordError);
    assertEquals(failExecutionRecordDTO.getDatasetId(), executionRecordError.getExecutionRun().getDatasetId());
    assertEquals(failExecutionRecordDTO.getExecutionId(), executionRecordError.getExecutionRun().getExecutionId());
    assertEquals(failExecutionRecordDTO.getExecutionName(), executionRecordError.getExecutionRun().getExecutionName());
    assertEquals(failExecutionRecordDTO.getExternalRecordId(), executionRecordError.getIdentifier().getExternalRecordId());
    assertEquals(failExecutionRecordDTO.getSourceRecordId(), executionRecordError.getIdentifier().getSourceRecordId());
    assertEquals(failExecutionRecordDTO.getRecordId(), executionRecordError.getIdentifier().getRecordId());
    assertNotNull(executionRecordError.getException());
    assertTrue(executionRecordError.getException().contains("IllegalArgumentException"));
    assertEquals(failExecutionRecordDTO.getExceptionInfoDTO().getMessage(), executionRecordError.getMessage());
  }
}
