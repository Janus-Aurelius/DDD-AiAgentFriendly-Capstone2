package com.retail.pim.catalog.infrastructure.persistence.entity;

import com.retail.pim.catalog.domain.enums.FamilyLifecycleState;
import com.retail.pim.catalog.domain.enums.ProductLifecycleState;
import com.retail.pim.catalog.domain.valueobjects.AttributeValue;
import com.retail.pim.catalog.infrastructure.config.JsonbConverters;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * JPA Persistence Entity mapping to table `catalog.product_family`.
 */
@Entity
@Table(name = "product_family", schema = "catalog")
public class ProductJpaEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "code", nullable = false, unique = true, length = 100)
    private String code;

    @Column(name = "name", nullable = false, length = 255)
    private String name;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Convert(converter = JsonbConverters.LocalizedDescriptionsConverter.class)
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "localized_descriptions", columnDefinition = "jsonb", nullable = false)
    private Map<String, String> localizedDescriptions = new HashMap<>();

    @Column(name = "category_id")
    private UUID categoryId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 50)
    private ProductLifecycleState status = ProductLifecycleState.DRAFT;

    @Convert(converter = JsonbConverters.StringSetConverter.class)
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "active_suspension_reasons", columnDefinition = "jsonb", nullable = false)
    private Set<String> activeSuspensionReasons = new HashSet<>();

    @Enumerated(EnumType.STRING)
    @Column(name = "lifecycle_state", length = 50)
    private FamilyLifecycleState lifecycleState = FamilyLifecycleState.FAMILY_DRAFT;

    @Convert(converter = JsonbConverters.AttributeMapConverter.class)
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "attributes", columnDefinition = "jsonb", nullable = false)
    private Map<String, AttributeValue> attributes = new HashMap<>();

    @Convert(converter = JsonbConverters.GenericMapConverter.class)
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "published_snapshot", columnDefinition = "jsonb")
    private Map<String, Object> publishedSnapshot;

    @Column(name = "revision_number", nullable = false)
    private int revisionNumber = 1;

    @OneToMany(mappedBy = "productFamily", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    private List<VariantJpaEntity> variants = new ArrayList<>();

    @Version
    @Column(name = "version")
    private Long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public ProductJpaEntity() {
    }

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public Map<String, String> getLocalizedDescriptions() {
        return localizedDescriptions;
    }

    public void setLocalizedDescriptions(Map<String, String> localizedDescriptions) {
        this.localizedDescriptions = localizedDescriptions != null ? localizedDescriptions : new HashMap<>();
    }

    public UUID getCategoryId() {
        return categoryId;
    }

    public void setCategoryId(UUID categoryId) {
        this.categoryId = categoryId;
    }

    public ProductLifecycleState getStatus() {
        return status;
    }

    public void setStatus(ProductLifecycleState status) {
        this.status = status;
    }

    public Map<String, AttributeValue> getAttributes() {
        return attributes;
    }

    public void setAttributes(Map<String, AttributeValue> attributes) {
        this.attributes = attributes != null ? attributes : new HashMap<>();
    }

    public Map<String, Object> getPublishedSnapshot() {
        return publishedSnapshot;
    }

    public void setPublishedSnapshot(Map<String, Object> publishedSnapshot) {
        this.publishedSnapshot = publishedSnapshot;
    }

    public int getRevisionNumber() {
        return revisionNumber;
    }

    public void setRevisionNumber(int revisionNumber) {
        this.revisionNumber = revisionNumber;
    }

    public List<VariantJpaEntity> getVariants() {
        return variants;
    }

    public void setVariants(List<VariantJpaEntity> variants) {
        this.variants = variants != null ? variants : new ArrayList<>();
    }

    public Long getVersion() {
        return version;
    }

    public void setVersion(Long version) {
        this.version = version;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }

    public Set<String> getActiveSuspensionReasons() {
        return activeSuspensionReasons;
    }

    public void setActiveSuspensionReasons(Set<String> activeSuspensionReasons) {
        this.activeSuspensionReasons = activeSuspensionReasons != null ? activeSuspensionReasons : new HashSet<>();
    }

    public FamilyLifecycleState getLifecycleState() {
        return lifecycleState;
    }

    public void setLifecycleState(FamilyLifecycleState lifecycleState) {
        this.lifecycleState = lifecycleState;
    }
}
