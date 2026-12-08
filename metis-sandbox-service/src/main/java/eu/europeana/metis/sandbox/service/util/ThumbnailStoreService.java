package eu.europeana.metis.sandbox.service.util;

import static java.lang.String.format;
import static java.util.Objects.requireNonNull;
import static java.util.stream.Collectors.joining;

import com.google.common.collect.Lists;
import eu.europeana.metis.mediaprocessing.model.Thumbnail;
import eu.europeana.metis.sandbox.common.exception.ServiceException;
import eu.europeana.metis.sandbox.common.exception.ThumbnailRemoveException;
import eu.europeana.metis.sandbox.common.exception.ThumbnailStoringException;
import eu.europeana.metis.sandbox.common.S3Bucket;
import eu.europeana.metis.sandbox.entity.ThumbnailIdEntity;
import eu.europeana.metis.sandbox.repository.ThumbnailIdRepository;
import java.io.IOException;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectsRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectsResponse;
import software.amazon.awssdk.services.s3.model.ObjectIdentifier;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Error;

/**
 * Service for handling the storage and removal of thumbnail images in an Amazon S3 bucket and maintaining corresponding metadata
 * in a database.
 */
@Service
public class ThumbnailStoreService {

  private static final int BATCH_SIZE = 1000;

  private final S3Client s3Client;

  private final String thumbnailsS3BucketName;

  private final ThumbnailIdRepository thumbnailIdRepository;

  /**
   * Constructor.
   *
   * @param s3Client the Amazon S3 client used for interacting with the S3 service
   * @param thumbnailsS3Bucket the S3 bucket where thumbnails are stored
   * @param thumbnailIdRepository the repository for storing and retrieving thumbnail metadata
   */
  public ThumbnailStoreService(S3Client s3Client, S3Bucket thumbnailsS3Bucket, ThumbnailIdRepository thumbnailIdRepository) {
    this.s3Client = s3Client;
    this.thumbnailsS3BucketName = requireNonNull(thumbnailsS3Bucket.name(), "Thumbnails bucket name must not be null");
    this.thumbnailIdRepository = thumbnailIdRepository;
  }

  /**
   * Stores a list of thumbnails in an S3 bucket and records their metadata in the database.
   *
   * <p>Ensures each thumbnail is stored in the S3 bucket, and metadata about the thumbnails is
   * saved into the database for tracking their association with the given dataset.
   * <p>Null thumbnails in the input list are ignored.
   *
   * @param thumbnails the list of thumbnails to be stored
   * @param datasetId the identifier of the dataset associated with the thumbnails
   * @throws NullPointerException if thumbnails or datasetId is null
   * @throws ThumbnailStoringException if a problem occurs during the storage of a thumbnail
   * @throws ServiceException if an error occurs while saving metadata to the database
   */
  public void store(List<Thumbnail> thumbnails, String datasetId) {
    requireNonNull(thumbnails, "Thumbnails must not be null");
    requireNonNull(datasetId, "Dataset id must not be null");

    // remove null objects
    List<Thumbnail> notNullThumbnails = thumbnails.stream().filter(Objects::nonNull).toList();

    // store each thumbnail in s3 bucket
    for (Thumbnail thumbnail : notNullThumbnails) {
      try (thumbnail) {
        store(thumbnail);
      } catch (IOException | SdkException e) {
        throw new ThumbnailStoringException(format("Issue processing thumbnail: [%s] ", thumbnail.getTargetName()), e);
      }
    }

    try {
      thumbnailIdRepository.saveAll(notNullThumbnails.stream()
                                                     .map(x -> new ThumbnailIdEntity(datasetId, x.getTargetName()))
                                                     .toList());
    } catch (RuntimeException e) {
      throw new ServiceException(format("Error saving thumbnail entities: [%s] for dataset: [%s]. ",
          notNullThumbnails.stream().map(Thumbnail::getTargetName).collect(joining(",")),
          datasetId), e);
    }
  }

  /**
   * Removes thumbnails and associated data for the given dataset ID.
   *
   * <p>Deletes thumbnail entries in batches from external storage and also removes
   * the corresponding metadata from the database.
   *
   * @param datasetId the unique identifier of the dataset whose thumbnails need to be removed
   * @throws ServiceException if there is an error during the deletion process.
   */
  @Transactional
  public void remove(String datasetId) {
    requireNonNull(datasetId, "Dataset id must not be null");

    // get thumbnails that belong to a given dataset
    List<ThumbnailIdEntity> thumbnailEntities = getThumbnailEntities(datasetId);

    // create objects for s3 batch deletes
    List<ObjectIdentifier> thumbnailKeys = thumbnailEntities.stream()
        .map(ThumbnailIdEntity::getThumbnailId)
        .map(thumbnailId -> ObjectIdentifier.builder().key(thumbnailId).build())
        .toList();

    // split deletes in batches (s3 supports a max of 1000 per batch) and delete in batches
    Lists.partition(thumbnailKeys, BATCH_SIZE).forEach(this::deleteBatch);

    // remove thumbnail info in the DB
    try {
      thumbnailIdRepository.deleteByDatasetId(datasetId);
    } catch (RuntimeException e) {
      throw new ServiceException(
          format("Error deleting thumbnail entities for dataset: [%s]. ", datasetId), e);
    }
  }

  private void store(Thumbnail thumbnail) throws IOException {
    PutObjectRequest putObjectRequest = PutObjectRequest.builder()
        .bucket(thumbnailsS3BucketName)
        .key(thumbnail.getTargetName())
        .contentType(thumbnail.getMimeType())
        .build();
    RequestBody requestBody = RequestBody.fromInputStream(thumbnail.getContentStream(), thumbnail.getContentSize());
    s3Client.putObject(putObjectRequest, requestBody);
  }

  private List<ThumbnailIdEntity> getThumbnailEntities(String datasetId) {
    try {
      return thumbnailIdRepository.findByDatasetId(datasetId);
    } catch (RuntimeException e) {
      throw new ServiceException(format("Error getting thumbnails for dataset [%s]. ", datasetId),
          e);
    }
  }

  private void deleteBatch(List<ObjectIdentifier> thumbnailKeys) {
    DeleteObjectsRequest deleteObjectsRequest = DeleteObjectsRequest.builder()
        .bucket(thumbnailsS3BucketName)
        .delete(delete -> delete.objects(thumbnailKeys).quiet(true))
        .build();

    DeleteObjectsResponse deleteObjectsResponse;
    try {
      deleteObjectsResponse = s3Client.deleteObjects(deleteObjectsRequest);
    } catch (SdkException e) {
      throw new ThumbnailRemoveException(e);
    }

    if (!deleteObjectsResponse.errors().isEmpty()) {
      List<String> failedThumbnailIds = deleteObjectsResponse.errors().stream().map(S3Error::key).toList();
      throw new ThumbnailRemoveException(failedThumbnailIds, null);
    }
  }
}
