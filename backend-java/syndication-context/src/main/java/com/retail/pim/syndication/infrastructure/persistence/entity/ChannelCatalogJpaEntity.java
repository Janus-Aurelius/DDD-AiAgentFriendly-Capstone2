package com.retail.pim.syndication.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * JPA entity mapping table `syndication.channel_catalog`.
 */
@Entity
@Table(name = "channel_catalog", schema = "syndication")
public class ChannelCatalogJpaEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "channel_code", nullable = false, unique = true, length = 100)
    private String channelCode;

    @Column(name = "destination_endpoint", length = 500)
    private String destinationEndpoint;

    @Column(name = "template_channel_name", nullable = false, length = 100)
    private String templateChannelName;

    @Column(name = "max_title_length", nullable = false)
    private int maxTitleLength = 200;

    @Column(name = "strip_html", nullable = false)
    private boolean stripHtml = true;

    @Column(name = "require_primary_image", nullable = false)
    private boolean requirePrimaryImage = true;

    @Column(name = "active", nullable = false)
    private boolean active = true;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public ChannelCatalogJpaEntity() {}

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }

    public String getChannelCode() { return channelCode; }
    public void setChannelCode(String channelCode) { this.channelCode = channelCode; }

    public String getDestinationEndpoint() { return destinationEndpoint; }
    public void setDestinationEndpoint(String destinationEndpoint) { this.destinationEndpoint = destinationEndpoint; }

    public String getTemplateChannelName() { return templateChannelName; }
    public void setTemplateChannelName(String templateChannelName) { this.templateChannelName = templateChannelName; }

    public int getMaxTitleLength() { return maxTitleLength; }
    public void setMaxTitleLength(int maxTitleLength) { this.maxTitleLength = maxTitleLength; }

    public boolean isStripHtml() { return stripHtml; }
    public void setStripHtml(boolean stripHtml) { this.stripHtml = stripHtml; }

    public boolean isRequirePrimaryImage() { return requirePrimaryImage; }
    public void setRequirePrimaryImage(boolean requirePrimaryImage) { this.requirePrimaryImage = requirePrimaryImage; }

    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }

    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
