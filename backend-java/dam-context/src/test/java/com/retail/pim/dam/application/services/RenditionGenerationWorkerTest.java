package com.retail.pim.dam.application.services;

import com.retail.pim.dam.domain.model.DigitalAsset;
import com.retail.pim.dam.domain.repository.DigitalAssetRepository;
import com.retail.pim.dam.domain.valueobjects.DRMLicense;
import com.retail.pim.dam.infrastructure.aws.S3AssetStorageRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RenditionGenerationWorkerTest {

    private DigitalAssetRepository assetRepository;
    private S3AssetStorageRepository s3Repository;
    private RenditionGenerationWorker worker;

    @BeforeEach
    void setUp() {
        assetRepository = mock(DigitalAssetRepository.class);
        s3Repository = new S3AssetStorageRepository();
        worker = new RenditionGenerationWorker(assetRepository, s3Repository);
    }

    @Test
    @DisplayName("processUploadedAsset should extract metadata and generate 3 channel renditions")
    void shouldGenerateThreeRenditions() {
        DigitalAsset asset = DigitalAsset.create(
                "master.tiff",
                "Master",
                "https://s3.example.com/raw/master.tiff",
                10000L,
                "image/tiff",
                DRMLicense.perpetual("Studio")
        );

        when(assetRepository.findById(asset.getId())).thenReturn(Optional.of(asset));
        when(assetRepository.save(any(DigitalAsset.class))).thenAnswer(inv -> inv.getArgument(0));

        worker.processUploadedAsset(asset.getId(), new byte[2048], "master.tiff");

        assertNotNull(asset.getMetadata());
        assertEquals(3, asset.getRenditions().size());
        verify(assetRepository).save(eq(asset));
    }
}
