package com.retail.pim.dam.application.services;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.retail.pim.dam.application.commands.LinkAssetToProductCommand;
import com.retail.pim.dam.application.commands.UploadAssetCommand;
import com.retail.pim.dam.domain.model.DigitalAsset;
import com.retail.pim.dam.domain.repository.DigitalAssetRepository;
import com.retail.pim.dam.domain.valueobjects.DRMLicense;
import com.retail.pim.dam.infrastructure.aws.S3AssetStorageRepository;
import com.retail.pim.dam.infrastructure.persistence.DamOutboxService;
import com.retail.pim.shared.domain.DomainEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AssetLifecycleServiceTest {

    private InMemoryDigitalAssetRepo assetRepository;
    private RecordingDamOutboxService outboxService;
    private AssetLifecycleService service;

    @BeforeEach
    void setUp() {
        assetRepository = new InMemoryDigitalAssetRepo();
        S3AssetStorageRepository s3Storage = new S3AssetStorageRepository();
        RenditionGenerationWorker renditionWorker = new RenditionGenerationWorker(assetRepository, s3Storage);
        outboxService = new RecordingDamOutboxService();
        service = new AssetLifecycleService(assetRepository, s3Storage, renditionWorker, null, outboxService);
    }

    @Test
    @DisplayName("uploadAsset should store binary, save aggregate, and stage outbox event")
    void shouldUploadAssetAndStageOutbox() {
        byte[] bytes = new byte[]{1, 2, 3, 4};

        DigitalAsset result = service.uploadAsset(new UploadAssetCommand(
                "photo.png", "Photo", bytes, "image/png", DRMLicense.perpetual("Studio")
        ));

        assertEquals("photo.png", result.getOriginalFileName());
        assertTrue(assetRepository.findById(result.getId()).isPresent());
        assertEquals(1, outboxService.savedEvents.size());
    }

    @Test
    @DisplayName("linkAssetToProduct should link asset and stage AssetLinkedToProduct in outbox")
    void shouldLinkAssetToProduct() {
        DigitalAsset asset = DigitalAsset.create(
                "photo.png", "Photo", "https://s3.example.com/raw/photo.png",
                100L, "image/png", DRMLicense.perpetual("Studio")
        );
        asset.clearDomainEvents();
        assetRepository.save(asset);
        UUID productId = UUID.randomUUID();

        service.linkAssetToProduct(new LinkAssetToProductCommand(asset.getId(), productId, "SKU-1", true));

        assertTrue(assetRepository.findById(asset.getId()).orElseThrow().getLinkedProductIds().contains(productId));
        assertEquals(1, outboxService.savedEvents.size());
    }

    @Test
    @DisplayName("evaluateDrmExpirations should deactivate expired assets and stage outbox events")
    void shouldEvaluateDrmExpirations() {
        DigitalAsset expiredAsset = DigitalAsset.create(
                "old.jpg", "Old", "https://s3.example.com/raw/old.jpg",
                100L, "image/jpeg",
                new DRMLicense("Vendor", Instant.now().minus(Duration.ofHours(1)), "Web", false)
        );
        expiredAsset.clearDomainEvents();
        assetRepository.save(expiredAsset);

        service.evaluateDrmExpirations();

        assertFalse(assetRepository.findById(expiredAsset.getId()).orElseThrow().isActive());
        assertEquals(1, outboxService.savedEvents.size());
    }

    private static class InMemoryDigitalAssetRepo implements DigitalAssetRepository {
        private final Map<UUID, DigitalAsset> store = new ConcurrentHashMap<>();

        @Override
        public DigitalAsset save(DigitalAsset asset) {
            store.put(asset.getId(), asset);
            return asset;
        }

        @Override
        public Optional<DigitalAsset> findById(UUID id) {
            return Optional.ofNullable(store.get(id));
        }

        @Override
        public List<DigitalAsset> findActiveAssetsWithLicenses() {
            return store.values().stream().filter(DigitalAsset::isActive).toList();
        }

        @Override
        public List<DigitalAsset> findByProductId(UUID productId) {
            return store.values().stream().filter(a -> a.getLinkedProductIds().contains(productId)).toList();
        }

        @Override
        public void deleteById(UUID id) {
            store.remove(id);
        }
    }

    private static class RecordingDamOutboxService extends DamOutboxService {
        final List<DomainEvent> savedEvents = new ArrayList<>();

        RecordingDamOutboxService() {
            super(null, new ObjectMapper());
        }

        @Override
        public void saveEvent(String aggregateType, UUID aggregateId, DomainEvent event) {
            savedEvents.add(event);
        }
    }
}
