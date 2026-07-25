package gr.tuc.distributed.worker.minio;

import io.minio.*;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

@Component
@Slf4j
public class WorkerMinioClient {

    private final MinioClient minioClient;
    private final String bucket;

    public WorkerMinioClient(
            @Value("${minio.endpoint}") String endpoint,
            @Value("${minio.access-key}") String accessKey,
            @Value("${minio.secret-key}") String secretKey,
            @Value("${minio.bucket}") String bucket) {

        this.minioClient = MinioClient.builder()
                .endpoint(endpoint)
                .credentials(accessKey, secretKey)
                .build();
        this.bucket = bucket;
    }

    /** download an object and return its content as a string. */
    public String downloadAsString(String objectKey) throws Exception {
        try (InputStream is = minioClient.getObject(
                GetObjectArgs.builder().bucket(bucket).object(objectKey).build())) {
            return new String(is.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /** download an object to a local file path. */
    public void downloadToFile(String objectKey, String localPath) throws Exception {
        minioClient.downloadObject(
                DownloadObjectArgs.builder()
                        .bucket(bucket)
                        .object(objectKey)
                        .filename(localPath)
                        .build());
        log.info("Downloaded {} -> {}", objectKey, localPath);
    }

    /** upload text content to MinIO, returns the object key. */
    public String uploadText(String objectKey, String content) throws Exception {
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
        minioClient.putObject(PutObjectArgs.builder()
                .bucket(bucket)
                .object(objectKey)
                .stream(new ByteArrayInputStream(bytes), bytes.length, -1)
                .contentType("text/plain")
                .build());
        log.info("Uploaded {} bytes -> {}", bytes.length, objectKey);
        return objectKey;
    }

    /** upload a local file to MinIO,returns the object key. */
    public String uploadFile(String objectKey, String localPath, String contentType) throws Exception {
        minioClient.uploadObject(UploadObjectArgs.builder()
                .bucket(bucket)
                .object(objectKey)
                .filename(localPath)
                .contentType(contentType)
                .build());
        log.info("Uploaded file {} -> {}", localPath, objectKey);
        return objectKey;
    }
}
