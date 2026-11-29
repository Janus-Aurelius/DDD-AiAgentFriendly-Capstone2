package com.retail.pim.dam.presentation.rest;

import com.retail.pim.dam.application.commands.LinkAssetToProductCommand;
import com.retail.pim.dam.application.commands.UploadAssetCommand;
import com.retail.pim.dam.application.services.AssetLifecycleService;
import com.retail.pim.dam.domain.model.DigitalAsset;
import com.retail.pim.dam.domain.model.Rendition;
import com.retail.pim.dam.domain.repository.DigitalAssetRepository;
import com.retail.pim.dam.domain.valueobjects.DRMLicense;
import com.retail.pim.shared.exceptions.ResourceNotFoundException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * REST Controller for Digital Asset Management (DAM):
 * upload, rendition lookup, product linking, and DRM license inspection.
 */
@RestController
@RequestMapping("/api/v1/dam/assets")
public class DigitalAssetController {

    private final AssetLifecycleService lifecycleService;
    private final DigitalAssetRepository assetRepository;

    public DigitalAssetController(AssetLifecycleService lifecycleService,
                                  DigitalAssetRepository assetRepository) {
        this.lifecycleService = lifecycleService;
        this.assetRepository = assetRepository;
    }

    public record AssetResponse(
            UUID id,
            String originalFileName,
            String title,
            String rawS3Url,
            boolean active,
            int renditionCount,
            Set<UUID> linkedProductIds,
            Instant createdAt
    ) {
        public static AssetResponse fromDomain(DigitalAsset asset) {
            return new AssetResponse(
                    asset.getId(),
                    asset.getOriginalFileName(),
                    asset.getTitle(),
                    asset.getRawS3Url(),
                    asset.isActive(),
                    asset.getRenditions().size(),
                    asset.getLinkedProductIds(),
                    asset.getCreatedAt()
            );
        }
    }

    public record RenditionResponse(
            UUID id,
            Rendition.RenditionType type,
            String s3Url,
            String format,
            int widthPx,
            int heightPx,
            long fileSizeBytes
    ) {
        public static RenditionResponse fromDomain(Rendition rendition) {
            return new RenditionResponse(
                    rendition.getId(),
                    rendition.getType(),
                    rendition.getS3Url(),
                    rendition.getFormat(),
                    rendition.getWidth(),
                    rendition.getHeight(),
                    rendition.getFileSizeBytes()
            );
        }
    }

    public record LinkProductRequest(UUID productId, String sku, boolean isPrimaryImage) {}

    public record MetadataUploadRequest(
            String fileName,
            String title,
            String mimeType,
            String licenseHolder,
            Instant expirationDate,
            String usageRights,
            boolean royaltyFree
    ) {}

    public record DrmLicenseResponse(
            UUID assetId,
            String licenseHolder,
            Instant expirationDate,
            String usageRights,
            boolean royaltyFree,
            boolean expired,
            boolean active
    ) {}

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<AssetResponse> uploadAsset(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "title", required = false) String title,
            @RequestParam(value = "licenseHolder", defaultValue = "Internal Corporate Rights") String licenseHolder,
            @RequestParam(value = "expirationDate", required = false) Instant expirationDate,
            @RequestParam(value = "usageRights", defaultValue = "All Channels Worldwide") String usageRights,
            @RequestParam(value = "royaltyFree", defaultValue = "true") boolean royaltyFree) throws IOException {

        DRMLicense license = new DRMLicense(licenseHolder, expirationDate, usageRights, royaltyFree);
        UploadAssetCommand command = new UploadAssetCommand(
                file.getOriginalFilename(),
                title,
                file.getBytes(),
                file.getContentType(),
                license
        );
        DigitalAsset created = lifecycleService.uploadAsset(command);
        return ResponseEntity.status(HttpStatus.CREATED).body(AssetResponse.fromDomain(created));
    }

    @PostMapping(value = "/metadata", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<AssetResponse> uploadMetadataAsset(@RequestBody MetadataUploadRequest request) {
        String holder = request.licenseHolder() != null ? request.licenseHolder() : "Internal Corporate Rights";
        DRMLicense license = new DRMLicense(holder, request.expirationDate(), request.usageRights(), request.royaltyFree());
        byte[] placeholder = request.fileName().getBytes(StandardCharsets.UTF_8);
        UploadAssetCommand command = new UploadAssetCommand(
                request.fileName(),
                request.title(),
                placeholder,
                request.mimeType() != null ? request.mimeType() : "application/octet-stream",
                license
        );
        DigitalAsset created = lifecycleService.uploadAsset(command);
        return ResponseEntity.status(HttpStatus.CREATED).body(AssetResponse.fromDomain(created));
    }

    @GetMapping("/{id}")
    public ResponseEntity<AssetResponse> getAsset(@PathVariable UUID id) {
        DigitalAsset asset = assetRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("DigitalAsset", id));
        return ResponseEntity.ok(AssetResponse.fromDomain(asset));
    }

    @GetMapping("/{id}/renditions")
    public ResponseEntity<List<RenditionResponse>> getRenditions(@PathVariable UUID id) {
        DigitalAsset asset = assetRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("DigitalAsset", id));
        List<RenditionResponse> renditions = asset.getRenditions().stream()
                .map(RenditionResponse::fromDomain)
                .toList();
        return ResponseEntity.ok(renditions);
    }

    @PostMapping("/{id}/links")
    public ResponseEntity<Void> linkAssetToProduct(
            @PathVariable UUID id,
            @RequestBody LinkProductRequest request) {
        lifecycleService.linkAssetToProduct(
                new LinkAssetToProductCommand(id, request.productId(), request.sku(), request.isPrimaryImage()));
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{id}/license")
    public ResponseEntity<DrmLicenseResponse> getDrmLicense(@PathVariable UUID id) {
        DigitalAsset asset = assetRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("DigitalAsset", id));
        DRMLicense license = asset.getLicense();
        return ResponseEntity.ok(new DrmLicenseResponse(
                asset.getId(),
                license.getLicenseHolder(),
                license.getExpirationDate(),
                license.getUsageRights(),
                license.isRoyaltyFree(),
                license.isExpired(),
                asset.isActive()
        ));
    }
}
