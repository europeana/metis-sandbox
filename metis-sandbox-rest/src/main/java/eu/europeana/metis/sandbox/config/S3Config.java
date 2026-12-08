package eu.europeana.metis.sandbox.config;

import eu.europeana.metis.sandbox.common.S3Bucket;
import java.net.URI;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;

@Configuration
class S3Config {

  @Value("${sandbox.s3.access-key}")
  private String accessKey;

  @Value("${sandbox.s3.secret-key}")
  private String secretKey;

  @Value("${sandbox.s3.endpoint}")
  private String endpoint;

  @Value("${sandbox.s3.signing-region}")
  private String signingRegion;

  @Value("${sandbox.s3.thumbnails-bucket}")
  private String thumbnailsBucket;

  @Bean
  S3Client s3Client() {
    AwsBasicCredentials awsBasicCredentials = AwsBasicCredentials.create(accessKey, secretKey);
    URI endpointUri = URI.create(endpoint.contains("://") ? endpoint : "https://" + endpoint);
    return S3Client.builder()
                   .credentialsProvider(StaticCredentialsProvider.create(awsBasicCredentials))
                   .endpointOverride(endpointUri)
                   .region(Region.of(signingRegion))
                   .forcePathStyle(true)
                   .build();
  }

  @Bean
  S3Bucket thumbnailsS3Bucket() {
    return new S3Bucket(thumbnailsBucket);
  }
}
