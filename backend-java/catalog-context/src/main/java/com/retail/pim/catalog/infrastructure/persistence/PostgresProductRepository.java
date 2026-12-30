package com.retail.pim.catalog.infrastructure.persistence;

import com.retail.pim.catalog.domain.enums.ProductLifecycleState;
import com.retail.pim.catalog.domain.model.ProductFamily;
import com.retail.pim.catalog.domain.model.Variant;
import com.retail.pim.catalog.domain.repository.ProductRepository;
import com.retail.pim.catalog.infrastructure.persistence.entity.ProductJpaEntity;
import com.retail.pim.catalog.infrastructure.persistence.entity.VariantJpaEntity;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Adapter: Implements the domain ProductRepository port for PostgreSQL persistence.
 * Performs deep mapping between Pure Java Domain Aggregates and JPA/JSONB Entities.
 */
@Repository
@Transactional(readOnly = true)
public class PostgresProductRepository implements ProductRepository {

    private final SpringDataProductFamilyJpaRepository jpaRepository;

    public PostgresProductRepository(SpringDataProductFamilyJpaRepository jpaRepository) {
        this.jpaRepository = jpaRepository;
    }

    @Override
    @Transactional
    public ProductFamily save(ProductFamily domain) {
        ProductJpaEntity entity = toJpaEntity(domain);
        jpaRepository.findById(domain.getId()).ifPresent(current -> {
            // A child-only save must dirty the root so Hibernate checks its version at flush.
            Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
            Instant next = current.getUpdatedAt().truncatedTo(ChronoUnit.MICROS).plus(1, ChronoUnit.MICROS);
            entity.setUpdatedAt(now.isAfter(next) ? now : next);
        });
        ProductJpaEntity saved = jpaRepository.saveAndFlush(entity);
        return toDomain(saved);
    }

    @Override
    public Optional<ProductFamily> findById(UUID id) {
        return jpaRepository.findById(id).map(this::toDomain);
    }

    @Override
    public Optional<ProductFamily> findByCode(String code) {
        return jpaRepository.findByCode(code.toUpperCase()).map(this::toDomain);
    }

    @Override
    public Optional<ProductFamily> findBySku(String sku) {
        if (sku == null || sku.isBlank()) {
            return Optional.empty();
        }
        return jpaRepository.findBySku(sku.trim().toUpperCase(Locale.ROOT)).map(this::toDomain);
    }

    @Override
    public Optional<ProductFamily> findByVariantId(UUID variantId) {
        return jpaRepository.findByVariantId(variantId).map(this::toDomain);
    }

    @Override
    public List<ProductFamily> findByStatus(ProductLifecycleState status, int page, int size) {
        return jpaRepository.findByStatus(status, PageRequest.of(page, size))
                .stream()
                .map(this::toDomain)
                .collect(Collectors.toList());
    }

    @Override
    public List<ProductFamily> findAll(int page, int size) {
        return jpaRepository.findAll(PageRequest.of(page, size))
                .stream()
                .map(this::toDomain)
                .collect(Collectors.toList());
    }

    @Override
    @Transactional
    public void deleteById(UUID id) {
        jpaRepository.deleteById(id);
    }

    @Override
    public boolean existsByCode(String code) {
        return jpaRepository.existsByCode(code.toUpperCase());
    }

    // --------------------------------------------------------------------------
    // DOMAIN <-> JPA ENTITY MAPPING
    // --------------------------------------------------------------------------

    private ProductJpaEntity toJpaEntity(ProductFamily domain) {
        ProductJpaEntity entity = new ProductJpaEntity();
        entity.setId(domain.getId());
        entity.setCode(domain.getCode());
        entity.setName(domain.getName());
        entity.setDescription(domain.getDescription());
        entity.setLocalizedDescriptions(domain.getLocalizedDescriptions());
        entity.setCategoryId(domain.getCategoryId());
        entity.setStatus(domain.getStatus());
        entity.getActiveSuspensionReasons().clear();
        entity.getActiveSuspensionReasons().addAll(domain.getActiveSuspensionReasons());
        entity.setLifecycleState(domain.getLifecycleState());
        entity.setAttributes(domain.getAttributes());
        entity.setPublishedSnapshot(domain.getPublishedSnapshot());
        entity.setRevisionNumber(domain.getRevisionNumber());
        entity.setVersion(domain.getVersion());
        entity.setCreatedAt(domain.getCreatedAt() != null ? domain.getCreatedAt() : Instant.now());
        entity.setUpdatedAt(domain.getUpdatedAt() != null ? domain.getUpdatedAt() : Instant.now());

        List<VariantJpaEntity> variantEntities = new ArrayList<>();
        for (Variant v : domain.getVariants()) {
            VariantJpaEntity ve = new VariantJpaEntity();
            ve.setId(v.getId());
            ve.setProductFamily(entity);
            ve.setSku(v.getSku());
            ve.setName(v.getName());
            ve.setPrice(v.getPrice());
            ve.setCurrency(v.getCurrency());
            ve.setDimensions(v.getDimensions());
            ve.setAttributes(v.getAttributes());
            ve.setDigitalAssets(v.getDigitalAssets());
            ve.setAvailabilityStatus(v.getAvailabilityStatus());
            ve.setActive(v.isActive());
            ve.setLifecycleState(v.getLifecycleState());
            ve.getActiveSuspensionReasons().addAll(v.getActiveSuspensionReasons());
            ve.getChannelStatusMap().putAll(v.getChannelStatusMap());
            ve.getMarketComplianceMap().putAll(v.getMarketComplianceMap());
            ve.getSuspendedComponents().addAll(v.getSuspendedComponents());
            ve.setEmbargoUntil(v.getEmbargoUntil());
            ve.setStreetDate(v.getStreetDate());
            ve.setBestseller(v.isBestseller());
            ve.setDisplayPriority(v.getDisplayPriority());
            ve.setPublishedVersion(v.getPublishedVersion());
            ve.setGtin(v.getGtin());
            ve.setFulfillmentMode(v.getFulfillmentMode());
            ve.setCreatedAt(v.getCreatedAt() != null ? v.getCreatedAt() : Instant.now());
            ve.setUpdatedAt(v.getUpdatedAt() != null ? v.getUpdatedAt() : Instant.now());
            variantEntities.add(ve);
        }
        entity.setVariants(variantEntities);

        return entity;
    }

    private ProductFamily toDomain(ProductJpaEntity entity) {
        List<Variant> variants = entity.getVariants() == null ? List.of() :
                entity.getVariants().stream().map(this::toDomain).toList();
        return ProductFamily.restore(
                entity.getId(),
                entity.getCode(),
                entity.getName(),
                entity.getDescription(),
                entity.getLocalizedDescriptions(),
                entity.getCategoryId(),
                entity.getStatus(),
                entity.getAttributes(),
                entity.getPublishedSnapshot(),
                entity.getRevisionNumber(),
                entity.getVersion(),
                entity.getActiveSuspensionReasons(),
                entity.getLifecycleState(),
                variants,
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }

    private Variant toDomain(VariantJpaEntity entity) {
        return Variant.restore(new Variant.StoredState(
                entity.getId(), entity.getSku(), entity.getName(), entity.getPrice(), entity.getCurrency(),
                entity.getDimensions(), entity.getAttributes(), entity.getDigitalAssets(), entity.getAvailabilityStatus(),
                entity.isActive(), entity.getLifecycleState(), entity.getActiveSuspensionReasons(),
                entity.getChannelStatusMap(), entity.getMarketComplianceMap(), entity.getSuspendedComponents(),
                entity.getEmbargoUntil(), entity.getStreetDate(), entity.isBestseller(), entity.getDisplayPriority(),
                entity.getPublishedVersion(), entity.getGtin(), entity.getFulfillmentMode(),
                entity.getCreatedAt(), entity.getUpdatedAt()
        ));
    }
}
