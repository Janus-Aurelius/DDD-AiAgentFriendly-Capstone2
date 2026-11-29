package com.retail.pim.dam.infrastructure.aws;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Repository;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Infrastructure Adapter: Interacts with S3 / MinIO object storage.
 * Uses RestClient against `pim.dam.s3.endpoint` when configured, with an
 * in-memory fallback for standalone/test profiles.
 */
@Repository
public class S3AssetStorageRepository {

    private static final Logger log = LoggerFactory.getLogger(S3AssetStorageRepository.class);
    private static final String DEFAULT_BUCKET = "enterprise-pim-dam-assets";

    private final String endpoint;
    private final String bucketName;
    private final RestClient restClient;
    private final Map<String, byte[]> standaloneStore = new ConcurrentHashMap<>();

    public S3AssetStorageRepository() {
        this("", DEFAULT_BUCKET);
    }

    @Autowired
    public S3AssetStorageRepository(
            @Value("${pim.dam.s3.endpoint:}") String endpoint,
            @Value("${pim.dam.s3.bucket:" + DEFAULT_BUCKET + "}") String bucketName) {
        this.endpoint = endpoint != null ? endpoint.trim().replaceAll("/+$", "") : "";
        this.bucketName = (bucketName != null && !bucketName.isBlank()) ? bucketName.trim() : DEFAULT_BUCKET;
        this.restClient = this.endpoint.isEmpty() ? null : RestClient.builder().baseUrl(this.endpoint).build();
    }

    public String uploadRawAsset(UUID assetId, String fileName, byte[] content, String mimeType) {
        String key = "raw/" + assetId + "/" + fileName;
        return putObject(key, content, mimeType);
    }

    public String uploadRendition(UUID assetId, String renditionName, byte[] content, String format) {
        String key = "renditions/" + assetId + "/" + renditionName + "." + format;
        return putObject(key, content, "image/" + format);
    }

    private String putObject(String key, byte[] content, String contentType) {
        byte[] safeBytes = content != null ? content : new byte[0];
        if (restClient != null) {
            log.info("MinIO/S3: PUT {}/{}/{} ({} bytes)", endpoint, bucketName, key, safeBytes.length);
            restClient.put()
                    .uri("/{bucket}/{key}", bucketName, key)
                    .contentType(contentType != null ? MediaType.parseMediaType(contentType) : MediaType.APPLICATION_OCTET_STREAM)
                    .body(safeBytes)
                    .retrieve()
                    .toBodilessEntity();
            return endpoint + "/" + bucketName + "/" + key;
        }
        standaloneStore.put(key, safeBytes);
        log.info("S3 Standalone Store: Stored object [{}] ({} bytes)", key, safeBytes.length);
        return "https://" + bucketName + ".s3.amazonaws.com/" + key;
    }

    public void deleteAsset(UUID assetId) {
        String prefix = assetId.toString();
        if (restClient != null) {
            log.info("MinIO/S3: Deleting objects for asset [{}] from bucket [{}]", prefix, bucketName);
            restClient.delete()
                    .uri("/{bucket}/raw/{id}", bucketName, prefix)
                    .retrieve()
                    .toBodilessEntity();
        } else {
            standaloneStore.keySet().removeIf(k -> k.contains(prefix));
            log.info("S3 Standalone Store: Deleted objects for asset [{}]", prefix);
        }
    }

    public CompletableFuture<Void> purgeAssetBinariesAsync(UUID assetId, String rawS3Url, List<String> renditionUrls) {
        return CompletableFuture.runAsync(() -> {
            log.info("S3 Lifecycle: Purging raw binary [{}] and [{}] renditions for asset [{}]",
                    rawS3Url, renditionUrls != null ? renditionUrls.size() : 0, assetId);
            deleteAsset(assetId);
        });
    }
}
