package eu.europeana.metis.sandbox.batch.dto;

import eu.europeana.indexing.tiers.model.TierResults;
import eu.europeana.metis.sandbox.common.ValidateObjectHelper;
import eu.europeana.metis.sandbox.common.batch.FullBatchJobType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import java.util.Set;
import java.util.function.Consumer;
import lombok.Builder;
import lombok.Getter;
import lombok.experimental.SuperBuilder;

/**
 * Data Transfer Object representing a successful execution record with additional details.
 */
@Getter
@SuperBuilder(builderMethodName = "internalBuilder")
public final class SuccessExecutionRecordDTO extends AbstractExecutionRecordDTO {

  // Null for new XML awaiting persistence.
  @Positive
  private final Long executionRecordContentId;
  @NotBlank
  private final String recordData;
  @Builder.Default
  private final Set<ExceptionInfoDTO> exceptionWarnings = Set.of();
  private final TierResults tierResults;

  private static SuccessExecutionRecordDTOBuilder<?, ?> internalBuilder() {
    return new SuccessExecutionRecordDTOBuilderImpl();
  }

  /**
   * Creates and validates a new instance of SuccessExecutionRecordDTO using the provided builder configuration.
   *
   * @param builderSetup Consumer for configuring the SuccessExecutionRecordDTOBuilder.
   * @return A validated instance of SuccessExecutionRecordDTO.
   */
  public static SuccessExecutionRecordDTO createValidated(Consumer<SuccessExecutionRecordDTOBuilder<?, ?>> builderSetup) {
    return ValidateObjectHelper.buildValidated(
        SuccessExecutionRecordDTO::internalBuilder,
        SuccessExecutionRecordDTOBuilder::build, builderSetup
    );
  }

  /**
   * Creates a validated copy of the given SuccessExecutionRecordDTO with updated execution identifiers.
   *
   * Steps that reuse XML require an existing content ID and unchanged record data.
   *
   * @param sourceSuccessExecutionRecordDTO The source SuccessExecutionRecordDTO to copy data from.
   * @param executionId The new execution ID to be applied.
   * @param executionName The new execution name to be applied.
   * @param builderSetup A consumer that allows additional configuration of the SuccessExecutionRecordDTOBuilder.
   * @return A validated new instance of SuccessExecutionRecordDTO with updated identifiers.
   * @throws IllegalArgumentException if the target step cannot reuse the supplied content
   */
  public static SuccessExecutionRecordDTO createCopyIdentifiersValidated(SuccessExecutionRecordDTO sourceSuccessExecutionRecordDTO,
      String executionId, String executionName, Consumer<SuccessExecutionRecordDTOBuilder<?, ?>> builderSetup) {
    boolean reuseContent = FullBatchJobType.valueOf(executionName).reusesRecordContent();
    if (reuseContent && sourceSuccessExecutionRecordDTO.getExecutionRecordContentId() == null) {
      throw new IllegalArgumentException(executionName + " requires persisted record content");
    }
    SuccessExecutionRecordDTO targetRecord = ValidateObjectHelper.buildValidated(
        SuccessExecutionRecordDTO::internalBuilder,
        SuccessExecutionRecordDTOBuilder::build, builder -> {
          builder.datasetId(sourceSuccessExecutionRecordDTO.getDatasetId());
          builder.executionId(executionId);
          builder.executionName(executionName);
          builder.externalRecordId(sourceSuccessExecutionRecordDTO.getExternalRecordId());
          builder.sourceRecordId(sourceSuccessExecutionRecordDTO.getSourceRecordId());
          builder.recordId(sourceSuccessExecutionRecordDTO.getRecordId());
        },
        builderSetup.andThen(builder -> builder.executionRecordContentId(
            reuseContent ? sourceSuccessExecutionRecordDTO.getExecutionRecordContentId() : null))
    );
    if (reuseContent && !sourceSuccessExecutionRecordDTO.getRecordData().equals(targetRecord.getRecordData())) {
      throw new IllegalArgumentException(executionName + " cannot change record content");
    }
    return targetRecord;
  }
}
