package com.vsos.backend.service.simulation;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.CreateBucketRequest;
import software.amazon.awssdk.services.s3.model.DeleteBucketRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** S3-compatible emulator only; does not establish AWS signature or expiry enforcement. */
@EnabledIfEnvironmentVariable(named = "VSOS_DLP_S3_ENDPOINT", matches = "http://127\\.0\\.0\\.1:[0-9]+")
class CarlaVideoStorageS3DemoTest {
    @Test void signedVideoUrlsReadOnlyTheExpectedNamespacedObject(@TempDir Path root) throws Exception {
        String endpoint = System.getenv("VSOS_DLP_S3_ENDPOINT");
        String bucket = "vsos-dlp-demo-" + UUID.randomUUID().toString().substring(0, 8);
        String oldId = System.getProperty("aws.accessKeyId"), oldSecret = System.getProperty("aws.secretAccessKey");
        System.setProperty("aws.accessKeyId", "demo-access"); System.setProperty("aws.secretAccessKey", "demo-secret");
        try (var s3 = S3Client.builder().endpointOverride(URI.create(endpoint)).region(Region.US_EAST_1)
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create("demo-access", "demo-secret")))
                .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).build()).build()) {
            s3.createBucket(CreateBucketRequest.builder().bucket(bucket).build());
            var storage = new CarlaVideoStorage(bucket, "us-east-1", endpoint, true, "isolated-demo");
            try {
                byte[] data = "demo-video-only".getBytes(java.nio.charset.StandardCharsets.UTF_8);
                Path file = Files.write(root.resolve("demo.mp4"), data);
                String stored = storage.upload(42, file);
                assertThat(storage.matches(42, stored)).isTrue();
                assertThat(storage.matches(43, stored)).isFalse();
                assertThat(storage.matches(42, "s3://other/isolated-demo/runs/42/video.mp4")).isFalse();
                String signed = storage.viewingUrl(42, true);
                assertThat(signed).contains("X-Amz-Expires=900");
                var response = HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create(signed)).GET().build(), HttpResponse.BodyHandlers.ofByteArray());
                assertThat(response.statusCode()).isEqualTo(200);
                assertThat(response.body()).isEqualTo(data);
            } finally {
                storage.close();
                s3.deleteObject(DeleteObjectRequest.builder().bucket(bucket).key("isolated-demo/runs/42/video.mp4").build());
                s3.deleteBucket(DeleteBucketRequest.builder().bucket(bucket).build());
            }
        } finally {
            if (oldId == null) System.clearProperty("aws.accessKeyId"); else System.setProperty("aws.accessKeyId", oldId);
            if (oldSecret == null) System.clearProperty("aws.secretAccessKey"); else System.setProperty("aws.secretAccessKey", oldSecret);
        }
    }
}
