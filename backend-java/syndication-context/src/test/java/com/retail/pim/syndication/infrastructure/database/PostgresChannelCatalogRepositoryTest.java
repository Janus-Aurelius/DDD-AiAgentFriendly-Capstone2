package com.retail.pim.syndication.infrastructure.database;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.retail.pim.syndication.domain.model.ChannelCatalog;
import com.retail.pim.syndication.domain.valueobjects.MappingTemplate;
import com.retail.pim.syndication.infrastructure.persistence.entity.ChannelCatalogJpaEntity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PostgresChannelCatalogRepositoryTest {

    private SpringDataChannelCatalogRepository jpaRepository;
    private PostgresChannelCatalogRepository repository;

    @BeforeEach
    void setUp() {
        jpaRepository = mock(SpringDataChannelCatalogRepository.class);
        repository = new PostgresChannelCatalogRepository(jpaRepository, new ObjectMapper());
    }

    @Test
    @DisplayName("save and findByChannelCode should round-trip ChannelCatalog with MappingTemplate")
    void shouldSaveAndFindByChannelCode() {
        ChannelCatalog catalog = new ChannelCatalog(
                UUID.randomUUID(),
                "AMAZON_US",
                "https://sellingpartnerapi-na.amazon.com",
                MappingTemplate.forAmazon(),
                true
        );

        when(jpaRepository.save(any(ChannelCatalogJpaEntity.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        repository.save(catalog);

        ArgumentCaptor<ChannelCatalogJpaEntity> captor = ArgumentCaptor.forClass(ChannelCatalogJpaEntity.class);
        verify(jpaRepository).save(captor.capture());

        when(jpaRepository.findByChannelCodeIgnoreCase("AMAZON_US")).thenReturn(Optional.of(captor.getValue()));

        Optional<ChannelCatalog> found = repository.findByChannelCode("AMAZON_US");
        assertTrue(found.isPresent());
        assertEquals("AMAZON_US", found.get().getChannelCode());
        assertEquals(200, found.get().getMappingTemplate().getMaxTitleLength());
        assertTrue(found.get().isActive());
    }
}
