package eu.europeana.metis.sandbox.service.util;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import eu.europeana.metis.mediaprocessing.model.Thumbnail;
import eu.europeana.metis.sandbox.common.exception.ServiceException;
import eu.europeana.metis.sandbox.common.exception.ThumbnailRemoveException;
import eu.europeana.metis.sandbox.common.exception.ThumbnailStoringException;
import eu.europeana.metis.sandbox.common.S3Bucket;
import eu.europeana.metis.sandbox.entity.ThumbnailIdEntity;
import eu.europeana.metis.sandbox.repository.ThumbnailIdRepository;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectsRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectsResponse;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Error;

@ExtendWith(MockitoExtension.class)
class ThumbnailStoreServiceTest {

  @Mock
  private S3Client s3Client;

  @Mock
  private ThumbnailIdRepository thumbnailIdRepository;

  private ThumbnailStoreService service;

  @BeforeEach
  void setup() {
    service = new ThumbnailStoreService(s3Client, new S3Bucket("bucket"), thumbnailIdRepository);
  }

  @Test
  void store_expectSuccess() throws IOException {
    Thumbnail thumbnail1 = mockThumbnail("image1");
    Thumbnail thumbnail2 = mockThumbnail("image2");

    service.store(List.of(thumbnail1, thumbnail2), "1");

    verify(s3Client, times(2)).putObject(any(PutObjectRequest.class), any(RequestBody.class));
    verify(thumbnailIdRepository).saveAll(anyList());
  }

  @Test
  void store_storingThumbnail_expectFail() throws IOException {
    Thumbnail thumbnail1 = mockThumbnail("image1");
    Thumbnail thumbnail2 = mock(Thumbnail.class);


    when(s3Client.putObject(any(PutObjectRequest.class), any(RequestBody.class)))
        .thenThrow(SdkClientException.create("Upload failed"));

    List<Thumbnail> thumbnailList = List.of(thumbnail1, thumbnail2);
    assertThrows(ThumbnailStoringException.class, () -> service.store(thumbnailList, "1"));

    verify(s3Client).putObject(any(PutObjectRequest.class), any(RequestBody.class));
    verifyNoMoreInteractions(s3Client);
    verifyNoInteractions(thumbnailIdRepository);
  }

  @Test
  void store_closingThumbnailException_expectFail() throws IOException {
    Thumbnail thumbnail1 = mockThumbnail("image1");
    Thumbnail thumbnail2 = mock(Thumbnail.class);

    doThrow(new IOException("Close failed")).when(thumbnail1).close();

    List<Thumbnail> thumbnailList = List.of(thumbnail1, thumbnail2);
    assertThrows(ThumbnailStoringException.class, () -> service.store(thumbnailList, "1"));

    verify(s3Client).putObject(any(PutObjectRequest.class), any(RequestBody.class));
    verifyNoMoreInteractions(s3Client);
    verifyNoInteractions(thumbnailIdRepository);
  }

  @Test
  void store_saveThumbnailToDB_expectFail() throws IOException {
    Thumbnail thumbnail1 = mockThumbnail("image1");
    Thumbnail thumbnail2 = mockThumbnail("image2");

    when(thumbnailIdRepository.saveAll(anyList()))
        .thenThrow(new RuntimeException("Fail", new Exception()));

    List<Thumbnail> thumbnailList = List.of(thumbnail1, thumbnail2);
    assertThrows(ServiceException.class,
        () -> service.store(thumbnailList, "1"));

    verify(s3Client, times(2)).putObject(any(PutObjectRequest.class), any(RequestBody.class));
    verify(thumbnailIdRepository).saveAll(anyList());
  }

  @Test
  void store_nullList_expectFail() {
    assertThrows(NullPointerException.class, () -> service.store(null, "1"));
  }

  @Test
  void store_nullDatasetId_expectFail() {
    List<Thumbnail> thumbnailList = List.of();
    assertThrows(NullPointerException.class, () -> service.store(thumbnailList, null));
  }

  @Test
  void remove_expectSuccess() {
    when(thumbnailIdRepository.findByDatasetId("1")).thenReturn(getThumbnailList());
    when(s3Client.deleteObjects(any(DeleteObjectsRequest.class)))
        .thenReturn(DeleteObjectsResponse.builder().build());

    service.remove("1");

    verify(s3Client).deleteObjects(any(DeleteObjectsRequest.class));
    verify(thumbnailIdRepository).deleteByDatasetId("1");
  }

  @Test
  void remove_failToGetThumbnailsByDatasetId_expectFail() {
    when(thumbnailIdRepository.findByDatasetId("1"))
        .thenThrow(new RuntimeException("Failed", new Exception()));
    assertThrows(ServiceException.class, () -> service.remove("1"));
  }

  @Test
  void remove_failToDeleteFromS3_expectFail() {
    List<ThumbnailIdEntity> thumbnailIdEntities = getThumbnailList();
    when(thumbnailIdRepository.findByDatasetId("1"))
        .thenReturn(thumbnailIdEntities);
    when(s3Client.deleteObjects(any(DeleteObjectsRequest.class)))
        .thenReturn(DeleteObjectsResponse.builder()
            .errors(S3Error.builder().key("thumbnail1").code("AccessDenied").build())
            .build());

    ThumbnailRemoveException thumbnailRemoveException =
        assertThrows(ThumbnailRemoveException.class, () -> service.remove("1"));
    assertTrue(thumbnailRemoveException.getMessage().contains("thumbnail1"));
    verify(thumbnailIdRepository, never()).deleteByDatasetId("1");
  }

  @Test
  void remove_s3_SdkClientException_expectFail() {
    List<ThumbnailIdEntity> thumbnailIdEntities = getThumbnailList();
    when(thumbnailIdRepository.findByDatasetId("1"))
        .thenReturn(thumbnailIdEntities);
    when(s3Client.deleteObjects(any(DeleteObjectsRequest.class)))
        .thenThrow(SdkClientException.create("Delete failed"));

    assertThrows(ThumbnailRemoveException.class, () -> service.remove("1"));
  }

  @Test
  void remove_failToDeleteFromLocalRecord_expectFail() {
    List<ThumbnailIdEntity> thumbnailIdEntities = getThumbnailList();
    when(thumbnailIdRepository.findByDatasetId("1"))
        .thenReturn(thumbnailIdEntities);
    when(s3Client.deleteObjects(any(DeleteObjectsRequest.class)))
        .thenReturn(DeleteObjectsResponse.builder().build());
    doThrow(new RuntimeException("Failed")).when(thumbnailIdRepository).deleteByDatasetId("1");
    assertThrows(ServiceException.class, () -> service.remove("1"));
  }

  @Test
  void remove_nullDatasetId_expectFail() {
    assertThrows(NullPointerException.class, () -> service.remove(null));
  }

  private Thumbnail mockThumbnail(String thumbnailName) throws IOException {
    Thumbnail thumbnail = mock(Thumbnail.class);
    when(thumbnail.getMimeType()).thenReturn("image/jpeg");
    when(thumbnail.getTargetName()).thenReturn(thumbnailName);
    when(thumbnail.getContentStream()).thenReturn(new ByteArrayInputStream(new byte[0]));
    return thumbnail;
  }

  private List<ThumbnailIdEntity> getThumbnailList() {
    return List.of(
        new ThumbnailIdEntity("1", "thumbnail1"),
        new ThumbnailIdEntity("1", "thumbnail2"),
        new ThumbnailIdEntity("1", "thumbnail3"),
        new ThumbnailIdEntity("1", "thumbnail4"),
        new ThumbnailIdEntity("1", "thumbnail5"));
  }
}
