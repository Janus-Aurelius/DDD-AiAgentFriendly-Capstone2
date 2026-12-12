package com.retail.pim.dam.presentation.rest;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.retail.pim.dam.application.services.AssetLifecycleService;
import com.retail.pim.dam.application.services.RenditionGenerationWorker;
import com.retail.pim.dam.domain.model.DigitalAsset;
import com.retail.pim.dam.domain.model.Rendition;
import com.retail.pim.dam.domain.repository.DigitalAssetRepository;
import com.retail.pim.dam.domain.valueobjects.DRMLicense;
import com.retail.pim.dam.infrastructure.aws.S3AssetStorageRepository;
import com.retail.pim.dam.infrastructure.persistence.DamOutboxService;
import com.retail.pim.shared.domain.DomainEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class DigitalAssetControllerTest {

    private InMemoryAssetRepo assetRepository;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        assetRepository = new InMemoryAssetRepo();
        S3AssetStorageRepository s3 = new S3AssetStorageRepository();
        RenditionGenerationWorker worker = new RenditionGenerationWorker(assetRepository, s3);
        DamOutboxService outbox = new DamOutboxService(null, new ObjectMapper()) {
            @Override
            public void saveEvent(String aggregateType, UUID aggregateId, DomainEvent event) {
                // no-op for controller test
            }
        };
        AssetLifecycleService lifecycleService = new AssetLifecycleService(assetRepository, s3, worker, null, outbox);
        DigitalAssetController controller = new DigitalAssetController(lifecycleService, assetRepository);
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Test
    @DisplayName("POST /api/v1/dam/assets should upload multipart asset and return 201")
    void shouldUploadMultipartAsset() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "hero.jpg", "image/jpeg", new byte[]{1, 2, 3, 4});

        mockMvc.perform(multipart("/api/v1/dam/assets")
                        .file(file)
                        .param("title", "Hero")
                        .param("licenseHolder", "Studio"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.originalFileName").value("hero.jpg"))
                .andExpect(jsonPath("$.active").value(true));
    }

    @Test
    @DisplayName("GET /api/v1/dam/assets/{id}/renditions should return renditions for asset")
    void shouldGetRenditions() throws Exception {
        DigitalAsset asset = DigitalAsset.create(
                "hero.jpg", "Hero", "https://s3.example.com/raw/hero.jpg",
                100L, "image/jpeg", DRMLicense.perpetual("Studio")
        );
        asset.addRendition(new Rendition(
                UUID.randomUUID(), Rendition.RenditionType.THUMBNAIL_100X100,
                "https://s3.example.com/thumb.jpg", "jpeg", 100, 100, 8192L
        ));
        assetRepository.save(asset);

        mockMvc.perform(get("/api/v1/dam/assets/{id}/renditions", asset.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].type").value("THUMBNAIL_100X100"))
                .andExpect(jsonPath("$[0].format").value("jpeg"));
    }

    @Test
    @DisplayName("POST /api/v1/dam/assets/{id}/links should link asset to product")
    void shouldLinkAssetToProduct() throws Exception {
        DigitalAsset asset = DigitalAsset.create(
                "hero.jpg", "Hero", "https://s3.example.com/raw/hero.jpg",
                100L, "image/jpeg", DRMLicense.perpetual("Studio")
        );
        assetRepository.save(asset);
        UUID productId = UUID.randomUUID();

        mockMvc.perform(post("/api/v1/dam/assets/{id}/links", asset.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":\"" + productId + "\",\"sku\":\"SKU-99\",\"isPrimaryImage\":true}"))
                .andExpect(status().isNoContent());

        assertTrue(assetRepository.findById(asset.getId()).orElseThrow().getLinkedProductIds().contains(productId));
    }

    @Test
    @DisplayName("GET /api/v1/dam/assets/{id}/license should return DRM license details")
    void shouldGetDrmLicense() throws Exception {
        DigitalAsset asset = DigitalAsset.create(
                "hero.jpg", "Hero", "https://s3.example.com/raw/hero.jpg",
                100L, "image/jpeg", DRMLicense.perpetual("Brand Studio")
        );
        assetRepository.save(asset);

        mockMvc.perform(get("/api/v1/dam/assets/{id}/license", asset.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.licenseHolder").value("Brand Studio"))
                .andExpect(jsonPath("$.royaltyFree").value(true))
                .andExpect(jsonPath("$.expired").value(false));
    }

    private static class InMemoryAssetRepo implements DigitalAssetRepository {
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
}
