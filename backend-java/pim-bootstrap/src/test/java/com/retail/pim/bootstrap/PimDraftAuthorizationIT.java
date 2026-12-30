package com.retail.pim.bootstrap;

import com.retail.pim.bootstrap.security.PimCommandFailures;
import com.retail.pim.bootstrap.security.PimDraftCommands;
import com.retail.pim.bootstrap.security.PimJwtIdentity;
import com.retail.pim.bootstrap.security.PimJwtIdentity.Actor;
import com.retail.pim.bootstrap.security.PimJwtIdentity.ActorType;
import com.retail.pim.catalog.application.commands.CreateDraftProductCommand;
import com.retail.pim.catalog.application.services.AuditedDraftCreation;
import com.retail.pim.catalog.domain.valueobjects.AttributeValue;
import com.retail.pim.taxonomy.domain.model.CategoryNode;
import com.retail.pim.taxonomy.domain.repository.CategoryRepository;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import com.retail.pim.catalog.application.services.ProductLifecycleService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PimDraftAuthorizationIT {
    private static final String ISSUER = "https://issuer.example.invalid";

    @Test
    void enforcesCategoryAndFieldsAndPersistsOnlyAtomicSuccess() throws Exception {
        try (var database = PostgresTestDatabase.create()) {
            database.installSchema();
            database.applyScript("05-catalog-draft-audit.sql");
            try (var app = database.startApplication()) {
                var jdbc = app.getBean(JdbcTemplate.class);
                var categories = app.getBean(CategoryRepository.class);
                UUID category = categories.save(CategoryNode.createRoot("LAB-DRAFT", "Lab", "")).getId();
                var identity = new PimJwtIdentity(ISSUER, "pim", Map.of("human", ActorType.HUMAN, "machine", ActorType.MACHINE));
                var draftService = app.getBean(AuditedDraftCreation.class);
                var grant = new PimDraftCommands.Grant(new Actor(ISSUER, "steward", ActorType.HUMAN),
                        category, Set.of("finish_note", "capacity"));
                var commands = new PimDraftCommands(identity, app.getBean(PimCommandFailures.class), draftService, "lab-v1", Map.of(category, Set.of("capacity")), List.of(grant));
                var steward = authenticated(identity, "human", "steward");
                var permitted = Map.of("finish_note", AttributeValue.ofString("matte"));
                var mixed = Map.of("finish_note", AttributeValue.ofString("matte"),
                        "capacity", AttributeValue.ofString("500 mL"));

                assertThatThrownBy(() -> commands.create(null, draft("ANONYMOUS", category, permitted)))
                        .isInstanceOf(AccessDeniedException.class);
                assertThatThrownBy(() -> commands.create(authenticated(identity, "machine", "steward"),
                        draft("MACHINE", category, permitted))).isInstanceOf(AccessDeniedException.class);
                assertThatThrownBy(() -> commands.create(authenticated(identity, "human", "other"),
                        draft("OTHER", category, permitted))).isInstanceOf(AccessDeniedException.class);
                assertThatThrownBy(() -> commands.create(steward, draft("OTHER-CATEGORY", UUID.randomUUID(), permitted)))
                        .isInstanceOf(AccessDeniedException.class);
                assertThatThrownBy(() -> commands.create(steward, draft("MIXED", category, mixed)))
                        .isInstanceOf(AccessDeniedException.class);
                assertThat(jdbc.queryForObject("SELECT count(*) FROM catalog.product_family", Long.class)).isZero();
                assertThat(jdbc.queryForObject("SELECT count(*) FROM catalog.draft_creation_audit", Long.class)).isZero();

                var accepted = commands.create(steward, draft("AUTHORIZED", category, permitted));
                assertThat(jdbc.queryForMap("""
                        SELECT actor_issuer, actor_subject, actor_type, family_id, category_id, policy_version, result_version
                        FROM catalog.draft_creation_audit WHERE decision_id = ?
                        """, accepted.id())).containsEntry("actor_subject", "steward")
                        .containsEntry("actor_issuer", ISSUER).containsEntry("actor_type", "HUMAN")
                        .containsEntry("family_id", accepted.familyId()).containsEntry("category_id", category)
                        .containsEntry("policy_version", "lab-v1").containsEntry("result_version", accepted.resultVersion());

                jdbc.execute("""
                        ALTER TABLE catalog.draft_creation_audit ADD CHECK (policy_version <> 'fail-audit')
                        """);
                var failing = new PimDraftCommands(identity, app.getBean(PimCommandFailures.class), draftService, "fail-audit", Map.of(category, Set.of("capacity")), List.of(grant));
                assertThatThrownBy(() -> failing.create(steward, draft("ROLLED-BACK", category, permitted)))
                        .isInstanceOf(DataIntegrityViolationException.class);
                assertThat(jdbc.queryForObject("SELECT count(*) FROM catalog.product_family WHERE code = 'ROLLED-BACK'",
                        Long.class)).isZero();
                assertThat(jdbc.queryForObject("SELECT count(*) FROM catalog.draft_creation_audit", Long.class)).isEqualTo(1);
                CommandFailureAssertions.assertRecorded(app, "DRAFT_CREATE");
                assertThat(jdbc.queryForObject("""
                        SELECT count(*) FROM pim_security.command_failure
                        WHERE operation = 'DRAFT_CREATE' AND reason = 'UNAVAILABLE'
                          AND actor_issuer = ? AND actor_subject = 'steward' AND actor_type = 'HUMAN'
                        """, Long.class, ISSUER)).isEqualTo(1L);
                assertThat(jdbc.queryForObject("""
                        SELECT count(*) FROM pim_security.command_failure
                        WHERE operation = 'DRAFT_CREATE' AND reason = 'DENIED' AND actor_issuer IS NULL
                        """, Long.class)).isEqualTo(1L);
            }
        }
    }

    @Test
    void editsOnlyTheExactDraftAndRollsBackWhenItsAuditFails() throws Exception {
        try (var database = PostgresTestDatabase.create()) {
            database.installSchema();
            database.applyScript("05-catalog-draft-audit.sql");
            database.applyScript("11-catalog-draft-edit-audit.sql");
            UUID familyId;
            try (var app = database.startApplication()) {
                var jdbc = app.getBean(JdbcTemplate.class);
                var catalog = app.getBean(ProductLifecycleService.class);
                var service = app.getBean(AuditedDraftCreation.class);
                UUID category = app.getBean(CategoryRepository.class).save(CategoryNode.createRoot("LAB-EDIT", "Lab", "")).getId();
                var initial = Map.of("finish_note", AttributeValue.ofString("matte"));
                var amended = Map.of("finish_note", AttributeValue.ofString("glossy"));
                var family = catalog.createDraftProduct(draft("EDIT-ME", category, initial));
                familyId = family.getId();
                var identity = new PimJwtIdentity(ISSUER, "pim", Map.of("human", ActorType.HUMAN, "machine", ActorType.MACHINE));
                var steward = authenticated(identity, "human", "steward");
                var actor = new Actor(ISSUER, "steward", ActorType.HUMAN);
                var grant = new PimDraftCommands.EditGrant(actor, familyId, category, Set.of("finish_note", "capacity"));
                var commands = new PimDraftCommands(identity, app.getBean(PimCommandFailures.class), service, "lab-edit", Map.of(category, Set.of("capacity")), List.of(), List.of(grant));
                UUID otherCategory = UUID.randomUUID();
                var wrongCategory = new PimDraftCommands(identity, app.getBean(PimCommandFailures.class), service,
                        "lab-edit", Map.of(otherCategory, Set.of("capacity")), List.of(),
                        List.of(new PimDraftCommands.EditGrant(actor, familyId, otherCategory, Set.of("finish_note"))));
                long version = family.getVersion();
                assertThatThrownBy(() -> commands.edit(steward, UUID.randomUUID(), version, amended))
                        .isInstanceOf(AccessDeniedException.class);
                assertThatThrownBy(() -> wrongCategory.edit(steward, familyId, version, amended))
                        .isInstanceOf(AccessDeniedException.class);
                assertThatThrownBy(() -> commands.edit(authenticated(identity, "machine", "steward"), familyId, version, amended))
                        .isInstanceOf(AccessDeniedException.class);
                assertThatThrownBy(() -> commands.edit(steward, familyId, version,
                        Map.of("finish_note", AttributeValue.ofString("glossy"), "capacity", AttributeValue.ofNumber(500, "mL"))))
                        .isInstanceOf(AccessDeniedException.class);
                assertThat(jdbc.queryForObject("SELECT count(*) FROM catalog.draft_edit_audit", Long.class)).isZero();
                assertThat(catalog.getProductById(familyId).getAttributes()).isEqualTo(initial);
                var edited = commands.edit(steward, familyId, version, amended);
                assertThat(jdbc.queryForMap("""
                        SELECT actor_issuer, actor_subject, family_id, category_id, expected_version, result_version
                        FROM catalog.draft_edit_audit WHERE decision_id = ?
                        """, edited.id())).containsEntry("actor_issuer", ISSUER).containsEntry("actor_subject", "steward")
                        .containsEntry("family_id", familyId).containsEntry("category_id", category)
                        .containsEntry("expected_version", version).containsEntry("result_version", edited.resultVersion());
                assertThatThrownBy(() -> commands.edit(steward, familyId, version, initial))
                        .isInstanceOf(OptimisticLockingFailureException.class);
                jdbc.execute("ALTER TABLE catalog.draft_edit_audit ADD CHECK (policy_version <> 'fail-audit')");
                var failing = new PimDraftCommands(identity, app.getBean(PimCommandFailures.class), service, "fail-audit", Map.of(category, Set.of("capacity")), List.of(), List.of(grant));
                assertThatThrownBy(() -> failing.edit(steward, familyId, edited.resultVersion(), initial))
                        .isInstanceOf(DataIntegrityViolationException.class);
                assertThat(catalog.getProductById(familyId).getVersion()).isEqualTo(edited.resultVersion());
                CommandFailureAssertions.assertRecorded(app, "DRAFT_EDIT");
            }
            try (var app = database.startApplication()) {
                var restored = app.getBean(ProductLifecycleService.class).getProductById(familyId);
                assertThat(restored.getAttributes()).containsExactlyEntriesOf(
                        Map.of("finish_note", AttributeValue.ofString("glossy")));
                assertThat(app.getBean(JdbcTemplate.class).queryForObject(
                        "SELECT count(*) FROM catalog.draft_edit_audit", Long.class)).isEqualTo(1L);
            }
        }
    }

    private static CreateDraftProductCommand draft(String code, UUID category, Map<String, AttributeValue> fields) {
        return new CreateDraftProductCommand(code, code, "", category, fields, null);
    }

    // SEC-003 verifies issuance and signature. These fixture authentications exercise the command boundary.
    private static JwtAuthenticationToken authenticated(PimJwtIdentity identity, String client, String subject) {
        Jwt jwt = Jwt.withTokenValue("fixture").header("alg", "RS256").issuer(ISSUER).subject(subject)
                .claim("azp", client).build();
        return (JwtAuthenticationToken) identity.authenticationConverter().convert(jwt);
    }
}
