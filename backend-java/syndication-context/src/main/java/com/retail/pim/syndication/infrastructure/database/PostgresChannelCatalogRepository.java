package com.retail.pim.syndication.infrastructure.database;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.retail.pim.syndication.domain.model.ChannelCatalog;
import com.retail.pim.syndication.domain.repository.ChannelCatalogRepository;
import com.retail.pim.syndication.domain.valueobjects.MappingTemplate;
import com.retail.pim.syndication.infrastructure.persistence.entity.ChannelCatalogJpaEntity;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * PostgreSQL / JPA implementation of ChannelCatalogRepository.
 */
@Repository
@Primary
public class PostgresChannelCatalogRepository implements ChannelCatalogRepository {

    private final SpringDataChannelCatalogRepository jpaRepository;
    @SuppressWarnings("unused")
    private final ObjectMapper objectMapper;

    public PostgresChannelCatalogRepository(SpringDataChannelCatalogRepository jpaRepository,
                                            ObjectMapper objectMapper) {
        this.jpaRepository = jpaRepository;
        this.objectMapper = objectMapper;
    }

    @Override
    @Transactional
    public ChannelCatalog save(ChannelCatalog channel) {
        ChannelCatalogJpaEntity saved = jpaRepository.save(toEntity(channel));
        return toDomain(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<ChannelCatalog> findById(UUID id) {
        return jpaRepository.findById(id).map(this::toDomain);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<ChannelCatalog> findByChannelCode(String channelCode) {
        if (channelCode == null) return Optional.empty();
        return jpaRepository.findByChannelCodeIgnoreCase(channelCode.trim()).map(this::toDomain);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ChannelCatalog> findAllActive() {
        return jpaRepository.findByActiveTrue().stream().map(this::toDomain).toList();
    }

    private ChannelCatalogJpaEntity toEntity(ChannelCatalog channel) {
        ChannelCatalogJpaEntity entity = new ChannelCatalogJpaEntity();
        entity.setId(channel.getId());
        entity.setChannelCode(channel.getChannelCode());
        entity.setDestinationEndpoint(channel.getDestinationEndpoint());
        MappingTemplate tpl = channel.getMappingTemplate();
        entity.setTemplateChannelName(tpl.getChannelName());
        entity.setMaxTitleLength(tpl.getMaxTitleLength());
        entity.setStripHtml(tpl.isStripHtml());
        entity.setRequirePrimaryImage(tpl.isRequirePrimaryImage());
        entity.setActive(channel.isActive());
        entity.setCreatedAt(channel.getCreatedAt() != null ? channel.getCreatedAt() : Instant.now());
        entity.setUpdatedAt(channel.getUpdatedAt() != null ? channel.getUpdatedAt() : Instant.now());
        return entity;
    }

    private ChannelCatalog toDomain(ChannelCatalogJpaEntity entity) {
        MappingTemplate tpl = new MappingTemplate(
                entity.getTemplateChannelName(),
                entity.getMaxTitleLength(),
                entity.isStripHtml(),
                entity.isRequirePrimaryImage()
        );
        return new ChannelCatalog(
                entity.getId(),
                entity.getChannelCode(),
                entity.getDestinationEndpoint(),
                tpl,
                entity.isActive()
        );
    }
}
