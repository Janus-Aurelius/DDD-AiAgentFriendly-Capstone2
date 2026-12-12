package com.retail.pim.dam.domain.model;

import com.retail.pim.dam.domain.events.AssetLicenseExpired;
import com.retail.pim.dam.domain.events.AssetLicenseExpiringSoon;
import com.retail.pim.dam.domain.events.AssetLinkedToProduct;
import com.retail.pim.dam.domain.events.AssetUploaded;
import com.retail.pim.dam.domain.valueobjects.DRMLicense;
import com.retail.pim.shared.exceptions.DomainException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DigitalAssetTest {

    @Test
    @DisplayName("create should register AssetUploaded event and set active=true")
    void shouldCreateAssetAndEmitUploadedEvent() {
        DigitalAsset asset = DigitalAsset.create(
                "hero.tiff",
                "Hero Product Shot",
                "https://s3.example.com/raw/hero.tiff",
                4096L,
                "image/tiff",
                DRMLicense.perpetual("Brand Studio")
        );

        assertTrue(asset.isActive());
        assertEquals(1, asset.getDomainEvents().size());
        assertInstanceOf(AssetUploaded.class, asset.getDomainEvents().get(0));
    }

    @Test
    @DisplayName("linkToProduct should link product and emit AssetLinkedToProduct when license is valid")
    void shouldLinkToProductWhenLicenseValid() {
        DigitalAsset asset = DigitalAsset.create(
                "hero.jpg",
                "Hero",
                "https://s3.example.com/raw/hero.jpg",
                1024L,
                "image/jpeg",
                DRMLicense.perpetual("Brand Studio")
        );
        asset.clearDomainEvents();

        UUID productId = UUID.randomUUID();
        asset.linkToProduct(productId, "SKU-001", true);

        assertTrue(asset.getLinkedProductIds().contains(productId));
        assertEquals(1, asset.getDomainEvents().size());
        assertInstanceOf(AssetLinkedToProduct.class, asset.getDomainEvents().get(0));
    }

    @Test
    @DisplayName("linkToProduct should throw DomainException when DRM license is expired")
    void shouldRejectLinkWhenLicenseExpired() {
        DRMLicense expired = new DRMLicense(
                "Getty Images",
                Instant.now().minus(Duration.ofHours(2)),
                "Web Only",
                false
        );
        DigitalAsset asset = DigitalAsset.create(
                "expired.jpg",
                "Expired",
                "https://s3.example.com/raw/expired.jpg",
                1024L,
                "image/jpeg",
                expired
        );

        assertThrows(DomainException.class, () -> asset.linkToProduct(UUID.randomUUID(), "SKU-002", false));
    }

    @Test
    @DisplayName("checkDrmExpiration should deactivate asset and register AssetLicenseExpired")
    void shouldDeactivateAssetOnDrmExpiration() {
        DRMLicense expired = new DRMLicense(
                "Shutterstock",
                Instant.now().minus(Duration.ofMinutes(5)),
                "Editorial",
                false
        );
        DigitalAsset asset = DigitalAsset.create(
                "shot.jpg",
                "Shot",
                "https://s3.example.com/raw/shot.jpg",
                2048L,
                "image/jpeg",
                expired
        );
        asset.clearDomainEvents();

        boolean deactivated = asset.checkDrmExpiration();

        assertTrue(deactivated);
        assertFalse(asset.isActive());
        assertEquals(1, asset.getDomainEvents().size());
        assertInstanceOf(AssetLicenseExpired.class, asset.getDomainEvents().get(0));
    }

    @Test
    @DisplayName("checkExpiringSoon should emit AssetLicenseExpiringSoon within 24h window")
    void shouldEmitPreWarningWithin24Hours() {
        DRMLicense expiringSoon = new DRMLicense(
                "Adobe Stock",
                Instant.now().plus(Duration.ofHours(12)),
                "Global Digital",
                false
        );
        DigitalAsset asset = DigitalAsset.create(
                "banner.png",
                "Banner",
                "https://s3.example.com/raw/banner.png",
                1024L,
                "image/png",
                expiringSoon
        );
        asset.clearDomainEvents();

        boolean warning = asset.checkExpiringSoon(Duration.ofHours(24));

        assertTrue(warning);
        assertTrue(asset.isActive());
        assertEquals(1, asset.getDomainEvents().size());
        assertInstanceOf(AssetLicenseExpiringSoon.class, asset.getDomainEvents().get(0));
    }
}
