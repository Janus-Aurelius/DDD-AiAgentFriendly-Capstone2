package com.retail.pim.taxonomy.infrastructure.persistence;

import com.retail.pim.shared.exceptions.DomainException;
import com.retail.pim.taxonomy.domain.model.CategoryNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClosureTableRepositoryImplTest {

    private ClosureTableRepositoryImpl repository;

    @BeforeEach
    void setUp() {
        DriverManagerDataSource ds = new DriverManagerDataSource(
                "jdbc:h2:mem:taxonomy_test_" + UUID.randomUUID() + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
                "sa",
                ""
        );
        JdbcTemplate jdbcTemplate = new JdbcTemplate(ds);
        jdbcTemplate.execute("CREATE SCHEMA IF NOT EXISTS taxonomy");
        jdbcTemplate.execute("""
                CREATE TABLE taxonomy.category_node (
                    id UUID PRIMARY KEY,
                    code VARCHAR(100) NOT NULL UNIQUE,
                    name VARCHAR(255) NOT NULL,
                    description TEXT,
                    parent_id UUID,
                    level INT NOT NULL DEFAULT 0,
                    created_at TIMESTAMP NOT NULL,
                    updated_at TIMESTAMP NOT NULL
                )
                """);
        jdbcTemplate.execute("""
                CREATE TABLE taxonomy.category_closure (
                    ancestor_id UUID NOT NULL,
                    descendant_id UUID NOT NULL,
                    depth INT NOT NULL,
                    PRIMARY KEY (ancestor_id, descendant_id)
                )
                """);
        repository = new ClosureTableRepositoryImpl(jdbcTemplate);
    }

    @Test
    @DisplayName("save, findAncestors, findDescendants should maintain depth ordering and detect cycles on moveCategory")
    void shouldMaintainClosureHierarchyAndDetectCycles() {
        CategoryNode root = repository.save(CategoryNode.createRoot("ELEC", "Electronics", "Root"));
        CategoryNode audio = repository.save(CategoryNode.createChild("AUDIO", "Audio", "Mid", root.getId(), root.getLevel()));
        CategoryNode earbuds = repository.save(CategoryNode.createChild("EARBUDS", "Earbuds", "Leaf", audio.getId(), audio.getLevel()));
        CategoryNode home = repository.save(CategoryNode.createRoot("HOME", "Home", "Alt root"));

        List<CategoryNode> ancestors = repository.findAncestors(earbuds.getId());
        assertEquals(3, ancestors.size());
        assertEquals("ELEC", ancestors.get(0).getCode());
        assertEquals("AUDIO", ancestors.get(1).getCode());
        assertEquals("EARBUDS", ancestors.get(2).getCode());

        List<CategoryNode> descendants = repository.findDescendants(root.getId());
        assertEquals(2, descendants.size());
        assertEquals("AUDIO", descendants.get(0).getCode());
        assertEquals("EARBUDS", descendants.get(1).getCode());

        // Cycle detection: cannot move root under its descendant earbuds
        assertThrows(DomainException.class, () -> repository.moveCategory(root.getId(), earbuds.getId()));

        // Valid move: move audio subtree under home
        repository.moveCategory(audio.getId(), home.getId());
        List<CategoryNode> movedAncestors = repository.findAncestors(earbuds.getId());
        assertEquals("HOME", movedAncestors.get(0).getCode());
        assertTrue(repository.findDescendants(root.getId()).isEmpty());
    }
}
