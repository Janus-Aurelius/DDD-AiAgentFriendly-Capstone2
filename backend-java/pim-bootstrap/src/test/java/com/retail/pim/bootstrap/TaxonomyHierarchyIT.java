package com.retail.pim.bootstrap;

import com.retail.pim.shared.exceptions.DomainException;
import com.retail.pim.taxonomy.application.facades.TaxonomyRuleFacts;
import com.retail.pim.taxonomy.domain.model.CategoryNode;
import com.retail.pim.taxonomy.domain.repository.CategoryRepository;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TaxonomyHierarchyIT {
    @Test
    void movesSubtreeAndMaintainsLevelsAndPathsAcrossRestart() throws Exception {
        try (var database = PostgresTestDatabase.create()) {
            database.installSchema();
            UUID leafId;
            try (var app = database.startApplication()) {
                var repo = app.getBean(CategoryRepository.class);
                var source = root(repo, "SOURCE");
                var destination = root(repo, "DESTINATION");
                var parent = child(repo, "PARENT", destination);
                var subtree = child(repo, "SUBTREE", source);
                var leaf = child(repo, "LEAF", subtree);
                leafId = leaf.getId();

                var staleChild = CategoryNode.createChild("LATE", "Late", "", subtree.getId(), subtree.getLevel());
                repo.moveCategory(subtree.getId(), parent.getId());
                assertThat(repo.save(staleChild).getLevel()).isEqualTo(3);
                assertThat(repo.findById(leafId)).get().extracting(CategoryNode::getLevel).isEqualTo(3);
                assertThat(repo.findAncestors(leafId)).extracting(CategoryNode::getCode)
                        .containsExactly("DESTINATION", "PARENT", "SUBTREE", "LEAF");
                assertThat(repo.findDescendants(source.getId())).isEmpty();

                var tx = new TransactionTemplate(app.getBean(PlatformTransactionManager.class));
                tx.executeWithoutResult(status -> {
                    repo.moveCategory(subtree.getId(), null);
                    assertThat(repo.findById(leafId)).get().extracting(CategoryNode::getLevel).isEqualTo(1);
                    status.setRollbackOnly();
                });
                assertThatThrownBy(() -> repo.deleteById(parent.getId())).isInstanceOf(DomainException.class);
                assertThatThrownBy(() -> repo.deleteById(leafId)).isInstanceOf(DomainException.class);
                assertThatThrownBy(() -> repo.moveCategory(parent.getId(), leafId)).isInstanceOf(DomainException.class);
                assertThatThrownBy(() -> repo.moveCategory(parent.getId(), parent.getId())).isInstanceOf(DomainException.class);
                assertHierarchy(app.getBean(JdbcTemplate.class));
            }
            try (var app = database.startApplication()) {
                assertThat(app.getBean(TaxonomyRuleFacts.class).categoryPath(leafId))
                        .containsExactly("DESTINATION", "PARENT", "SUBTREE", "LEAF");
                assertHierarchy(app.getBean(JdbcTemplate.class));
            }
        }
    }

    @Test
    void reciprocalMovesSerializeAndRejectTheSecondCycle() throws Exception {
        try (var database = PostgresTestDatabase.create()) {
            database.installSchema();
            try (var app = database.startApplication()) {
                var repo = app.getBean(CategoryRepository.class);
                var first = root(repo, "FIRST");
                var second = root(repo, "SECOND");
                var tx = new TransactionTemplate(app.getBean(PlatformTransactionManager.class));
                var executor = Executors.newSingleThreadExecutor();
                try {
                    var started = new CountDownLatch(1);
                    var competing = tx.execute(status -> {
                        repo.moveCategory(first.getId(), second.getId());
                        var future = executor.submit(() -> {
                            started.countDown();
                            repo.moveCategory(second.getId(), first.getId());
                        });
                        assertThatCode(() -> assertThat(started.await(5, TimeUnit.SECONDS)).isTrue())
                                .doesNotThrowAnyException();
                        assertThatThrownBy(() -> future.get(250, TimeUnit.MILLISECONDS))
                                .isInstanceOf(TimeoutException.class);
                        return future;
                    });
                    assertThatThrownBy(() -> competing.get(10, TimeUnit.SECONDS))
                            .isInstanceOf(ExecutionException.class).hasCauseInstanceOf(DomainException.class);
                } finally {
                    executor.shutdownNow();
                }
                assertThat(repo.findAncestors(first.getId())).extracting(CategoryNode::getCode)
                        .containsExactly("SECOND", "FIRST");
                assertThat(repo.findAncestors(second.getId())).extracting(CategoryNode::getCode)
                        .containsExactly("SECOND");
                assertHierarchy(app.getBean(JdbcTemplate.class));
            }
        }
    }

    private static CategoryNode root(CategoryRepository repo, String code) {
        return repo.save(CategoryNode.createRoot(code, code, ""));
    }

    private static CategoryNode child(CategoryRepository repo, String code, CategoryNode parent) {
        return repo.save(CategoryNode.createChild(code, code, "", parent.getId(), parent.getLevel()));
    }

    private static void assertHierarchy(JdbcTemplate jdbc) {
        assertThat(jdbc.queryForObject("""
                WITH RECURSIVE tree(ancestor_id, descendant_id, depth) AS (
                    SELECT id, id, 0 FROM taxonomy.category_node
                    UNION ALL
                    SELECT tree.ancestor_id, child.id, tree.depth + 1
                    FROM tree JOIN taxonomy.category_node child ON child.parent_id = tree.descendant_id
                    WHERE tree.depth < (SELECT count(*) FROM taxonomy.category_node)
                ), differences AS (
                    (SELECT * FROM tree EXCEPT SELECT ancestor_id, descendant_id, depth FROM taxonomy.category_closure)
                    UNION ALL
                    (SELECT ancestor_id, descendant_id, depth FROM taxonomy.category_closure EXCEPT SELECT * FROM tree)
                )
                SELECT count(*) FROM differences
                """, Long.class)).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM taxonomy.category_node node
                WHERE node.level <> (SELECT max(depth) FROM taxonomy.category_closure WHERE descendant_id = node.id)
                """, Long.class)).isZero();
    }
}
