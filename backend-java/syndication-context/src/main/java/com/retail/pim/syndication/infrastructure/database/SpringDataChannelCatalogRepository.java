package com.retail.pim.syndication.infrastructure.database;

import com.retail.pim.syndication.infrastructure.persistence.entity.ChannelCatalogJpaEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SpringDataChannelCatalogRepository extends JpaRepository<ChannelCatalogJpaEntity, UUID> {

    Optional<ChannelCatalogJpaEntity> findByChannelCodeIgnoreCase(String channelCode);

    List<ChannelCatalogJpaEntity> findByActiveTrue();
}
