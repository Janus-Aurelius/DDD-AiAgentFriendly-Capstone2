package com.retail.pim.bootstrap;

import com.retail.pim.bootstrap.security.*;
import com.retail.pim.bootstrap.security.PimJwtIdentity.Actor;
import com.retail.pim.bootstrap.security.PimJwtIdentity.ActorType;
import com.retail.pim.catalog.application.commands.CreateDraftProductCommand;
import com.retail.pim.catalog.application.facades.CatalogReleaseHistory;
import com.retail.pim.catalog.application.services.CatalogReleaseRecorder.Publisher;
import com.retail.pim.catalog.application.services.ProductLifecycleService;
import com.retail.pim.catalog.domain.model.Variant;
import com.retail.pim.catalog.domain.repository.ProductRepository;
import com.retail.pim.catalog.domain.valueobjects.AttributeValue;
import com.retail.pim.catalog.domain.valueobjects.DigitalAsset;
import com.retail.pim.catalog.domain.valueobjects.Dimensions;
import com.retail.pim.catalog.infrastructure.persistence.PostgresProposalSubmissions;
import com.retail.pim.catalog.infrastructure.persistence.PostgresProposalSubmissions.Evidence;
import com.retail.pim.catalog.infrastructure.persistence.PostgresProposalSubmissions.Outcome;
import com.retail.pim.catalog.infrastructure.persistence.PostgresProposalSubmissions.Target;
import com.retail.pim.catalog.infrastructure.persistence.RecoveryFactRelay;
import com.retail.pim.syndication.infrastructure.database.RecoveryChannelInbox;
import com.retail.pim.taxonomy.application.facades.CategorySchemas.Definition;
import com.retail.pim.taxonomy.application.facades.CategorySchemas.Type;
import com.retail.pim.taxonomy.application.facades.TaxonomyReleaseReadGuard;
import com.retail.pim.taxonomy.application.services.CategorySchemaService;
import com.retail.pim.taxonomy.domain.model.CategoryNode;
import com.retail.pim.taxonomy.domain.model.compliance.*;
import com.retail.pim.taxonomy.domain.repository.CategoryRepository;
import com.retail.pim.taxonomy.domain.repository.ComplianceRuleRepository;
import java.lang.management.ManagementFactory;
import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.*;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.OffsetSpec;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.test.EmbeddedKafkaKraftBroker;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/** Opt-in DEC-08 E-08 lab. Ordinary CI does not select the timed workload. */
@EnabledIfSystemProperty(named = "pim.e08", matches = "true")
class RecoveryWorkloadLab {
    private static final String ISSUER = "https://e08.example.invalid";
    private static final String MARKET = "VN";
    private static final String CHANNEL = "ONLINE";
    private static final Map<String, AttributeValue> FACTS = Map.of("capacity", AttributeValue.ofNumber(350, "mL"));
    private static final int OPERATIONS_PER_BLOCK = 20;
    private static final int WARMUP_BLOCKS = 3;
    private static final int FORMAL_BLOCKS = 90;

    @Test
    void measureGovernedWorkload() throws Exception {
        boolean pilot = Boolean.getBoolean("pim.e08.pilot");
        int blocks = pilot ? 2 : FORMAL_BLOCKS;
        for (int run = 1; run <= (pilot ? 1 : 3); run++) {
            measure(run, blocks, pilot);
        }
    }

    private void measure(int run, int blocks, boolean pilot) throws Exception {
        try (var database = PostgresTestDatabase.create()) {
            database.installSchema();
            for (String script : List.of("06-scoped-compliance-holds.sql", "07-scoped-policy-assessment.sql",
                    "08-category-schema-versions.sql", "09-release-eligibility-evidence.sql",
                    "10-catalog-release-history.sql", "12-catalog-proposal-submissions.sql",
                    "13-catalog-proposal-review.sql", "17-catalog-proposal-confidence.sql",
                    "18-catalog-proposal-review-fields.sql", "20-catalog-proposal-promotion.sql",
                    "21-catalog-recovery-outbox.sql", "22-catalog-recovery-relay.sql", "23-syndication-recovery-inbox.sql")) {
                database.applyScript(script);
            }
            var broker = new EmbeddedKafkaKraftBroker(1, 1, RecoveryChannelInbox.TOPIC);
            broker.afterPropertiesSet();
            try (var app = deliveryApp(database, broker);
                 var monitor = Admin.create(Map.of("bootstrap.servers", broker.getBrokersAsString()))) {
                var fixture = new Workload(app, WARMUP_BLOCKS + blocks + 1);
                var relay = app.getBean(RecoveryFactRelay.class);
                var lag = new ConcurrentHashMap<UUID, Double>();
                var worker = Executors.newScheduledThreadPool(2);
                try {
                    var relayErrors = new ConcurrentLinkedQueue<String>();
                    var poll = worker.scheduleWithFixedDelay(() -> {
                        try {
                            relay.relayNext();
                        } catch (RuntimeException failure) {
                            relayErrors.add(failure.getClass().getSimpleName());
                        }
                    }, 0, 2, TimeUnit.SECONDS);
                    var observation = worker.scheduleWithFixedDelay(() -> observe(fixture.jdbc, lag),
                            0, 100, TimeUnit.MILLISECONDS);
                    runPhase(fixture, 0, WARMUP_BLOCKS, run, null, monitor);
                    await(fixture.jdbc, WARMUP_BLOCKS);
                    observe(fixture.jdbc, lag);
                    var warmEvents = Set.copyOf(lag.keySet());
                    var measurements = new Measurements();
                    var environment = (com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
                    long cpuStart = environment.getProcessCpuTime();
                    long start = System.nanoTime();
                    runPhase(fixture, WARMUP_BLOCKS, blocks, run, measurements, monitor);
                    long cpuMillis = TimeUnit.NANOSECONDS.toMillis(environment.getProcessCpuTime() - cpuStart);
                    double elapsed = (System.nanoTime() - start) / 1e9;
                    await(fixture.jdbc, WARMUP_BLOCKS + measurements.published);
                    observe(fixture.jdbc, lag);
                    var measuredLag = lag.entrySet().stream().filter(entry -> !warmEvents.contains(entry.getKey()))
                            .map(Map.Entry::getValue).toList();
                    measurements.report(run, pilot, elapsed, cpuMillis, measuredLag, relayErrors);
                    assertThat(observation.isDone()).isFalse();
                    assertThat(measuredLag).hasSize(measurements.published);
                    assertThat(measurements.errors).isEmpty();
                    assertThat(relayErrors).isEmpty();

                    poll.cancel(false);
                    var stopped = new CountDownLatch(1);
                    app.getBean(KafkaListenerEndpointRegistry.class).getListenerContainer("pimRecoveryChannel")
                            .stop(stopped::countDown);
                    assertThat(stopped.await(10, TimeUnit.SECONDS)).isTrue();
                    var node = broker.getCluster().brokers().values().iterator().next();
                    node.shutdown();
                    node.awaitShutdown();
                    fixture.publish(WARMUP_BLOCKS + blocks);
                    assertThat(fixture.jdbc.queryForObject("""
                            SELECT count(*) FROM catalog.recovery_fact_outbox WHERE status = 'PENDING'
                            """, Integer.class)).isEqualTo(1);
                    observation.cancel(false);
                    app.close();
                    long faultStart = System.nanoTime();
                    node.startup();
                    broker.getCluster().waitForReadyBrokers();
                    try (var recovered = deliveryApp(database, broker)) {
                        assertThat(recovered.getBean(RecoveryFactRelay.class).relayNext()).isTrue();
                        var jdbc = recovered.getBean(JdbcTemplate.class);
                        await(jdbc, WARMUP_BLOCKS + measurements.published + 1, 90);
                        assertThat(jdbc.queryForObject("SELECT count(*) FROM syndication.recovery_quarantine", Long.class)).isZero();
                    }
                    System.out.printf(Locale.ROOT, "E08 run=%d broker-restart-to-inbox-ms=%.2f%n",
                            run, (System.nanoTime() - faultStart) / 1e6);
                } finally {
                    worker.shutdownNow();
                    assertThat(worker.awaitTermination(15, TimeUnit.SECONDS)).isTrue();
                }
            } finally {
                broker.destroy();
            }
        }
    }

    private static org.springframework.context.ConfigurableApplicationContext deliveryApp(
            PostgresTestDatabase database, EmbeddedKafkaKraftBroker broker) {
        return database.startApplication(context -> TestPropertyValues.of(
                "pim.recovery.scoped-policy=true", "pim.recovery.scoped-holds=true",
                "pim.recovery.fact-outbox=true", "pim.recovery.fact-relay=true", "pim.recovery.channel-consumer=true",
                "spring.kafka.consumer.auto-offset-reset=earliest",
                "spring.kafka.bootstrap-servers=" + broker.getBrokersAsString()).applyTo(context));
    }

    private static void runPhase(Workload fixture, int offset, int blocks, int run, Measurements result,
                                 Admin monitor) throws Exception {
        long start = System.nanoTime();
        for (int block = 0; block < blocks; block++) {
            for (int slot = 0; slot < OPERATIONS_PER_BLOCK; slot++) {
                int index = block * OPERATIONS_PER_BLOCK + slot;
                long due = start + index * 1_000_000_000L / 3;
                long left = due - System.nanoTime();
                if (left > 0) {
                    TimeUnit.NANOSECONDS.sleep(left);
                }
                int operation = (slot * 7) % OPERATIONS_PER_BLOCK;
                long began = System.nanoTime();
                String error = null;
                try {
                    switch (operation) {
                        case 18 -> fixture.review(offset + block);
                        case 19 -> fixture.publish(offset + block);
                        case 14, 15, 16, 17 -> fixture.propose();
                        default -> fixture.read();
                    }
                } catch (RuntimeException | AssertionError failure) {
                    if (result == null) {
                        throw failure;
                    }
                    error = failure.getClass().getSimpleName();
                }
                if (result != null) {
                    result.record(operation, due, began, error);
                    if (index % 90 == 0) {
                        resources(fixture.jdbc, monitor, run, index);
                    }
                }
            }
        }
        long tail = start + blocks * OPERATIONS_PER_BLOCK * 1_000_000_000L / 3 - System.nanoTime();
        if (tail > 0) {
            TimeUnit.NANOSECONDS.sleep(tail);
        }
    }

    private static void resources(JdbcTemplate jdbc, Admin monitor, int run, int index) {
        try {
            var partitions = monitor.describeLogDirs(List.of(0)).allDescriptions().get(2, TimeUnit.SECONDS);
            long kafkaBytes = partitions.values().stream().flatMap(dirs -> dirs.values().stream())
                    .flatMap(dir -> dir.replicaInfos().values().stream()).mapToLong(info -> info.size()).sum();
            var partition = new TopicPartition(RecoveryChannelInbox.TOPIC, 0);
            var offsets = monitor.listConsumerGroupOffsets(RecoveryChannelInbox.GROUP)
                    .partitionsToOffsetAndMetadata().get(2, TimeUnit.SECONDS);
            long consumerOffset = offsets.containsKey(partition) ? offsets.get(partition).offset() : 0;
            long head = monitor.listOffsets(Map.of(partition, OffsetSpec.latest())).all()
                    .get(2, TimeUnit.SECONDS).get(partition).offset();
            var db = jdbc.queryForMap("""
                    SELECT pg_database_size(current_database()) AS bytes, numbackends, blks_read, blks_hit
                    FROM pg_stat_database WHERE datname = current_database()
                    """);
            System.out.printf("E08 sample run=%d index=%d heapBytes=%d kafkaLogBytes=%d groupOffset=%d brokerLag=%d pg=%s%n",
                    run, index, ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed(),
                    kafkaBytes, consumerOffset, head - consumerOffset, db);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(interrupted);
        } catch (ExecutionException | TimeoutException | RuntimeException failure) {
            System.out.printf("E08 sampleUnavailable run=%d index=%d type=%s%n", run, index, failure.getClass().getSimpleName());
        }
    }

    private static void observe(JdbcTemplate jdbc, Map<UUID, Double> lag) {
        jdbc.query("""
                SELECT o.event_id, extract(epoch FROM clock_timestamp() - o.recorded_at) * 1000 AS lag_ms
                FROM catalog.recovery_fact_outbox o JOIN syndication.recovery_inbox i USING (event_id)
                """, row -> {
            lag.putIfAbsent(row.getObject(1, UUID.class), row.getDouble(2));
        });
    }

    private static void await(JdbcTemplate jdbc, int expected) throws InterruptedException {
        await(jdbc, expected, 30);
    }

    private static void await(JdbcTemplate jdbc, int expected, int seconds) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
        do {
            if (jdbc.queryForObject("SELECT count(*) FROM syndication.recovery_inbox", Integer.class) == expected) {
                return;
            }
            Thread.sleep(100);
        } while (System.nanoTime() < deadline);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM syndication.recovery_inbox", Integer.class)).isEqualTo(expected);
    }

    private static final class Measurements {
        private final List<Double> reads = new ArrayList<>();
        private final List<Double> writes = new ArrayList<>();
        private final List<Double> lateness = new ArrayList<>();
        private final Map<String, Integer> errors = new TreeMap<>();
        private int published;

        private void record(int operation, long due, long began, String error) {
            (operation < 14 ? reads : writes).add((System.nanoTime() - began) / 1e6);
            lateness.add((began - due) / 1e6);
            if (error != null) {
                errors.merge(error, 1, Integer::sum);
            } else if (operation == 19) {
                published++;
            }
        }

        private void report(int run, boolean pilot, double elapsed, long cpuMillis,
                            Collection<Double> lag, Collection<String> relayErrors) {
            System.out.printf(Locale.ROOT,
                    "E08 run=%d pilot=%s reads=%d writes=%d elapsed=%.3fs attemptedRate=%.4f successfulRate=%.4f errors=%s "
                            + "readMs=%s writeMs=%s startDelayMs=%s inboxObservedMs=%s processCpuMs=%d relayErrors=%s%n",
                    run, pilot, reads.size(), writes.size(), elapsed, (reads.size() + writes.size()) / elapsed,
                    (reads.size() + writes.size() - errors.values().stream().mapToInt(Integer::intValue).sum()) / elapsed,
                    errors, distribution(reads), distribution(writes), distribution(lateness), distribution(lag),
                    cpuMillis, relayErrors);
        }

        private static String distribution(Collection<Double> values) {
            if (values.isEmpty()) {
                return "N/A";
            }
            var ordered = values.stream().sorted().toList();
            return String.format(Locale.ROOT, "[p50=%.2f,p95=%.2f,p99=%.2f,max=%.2f]",
                    quantile(ordered, .50), quantile(ordered, .95), quantile(ordered, .99), ordered.get(ordered.size() - 1));
        }

        private static double quantile(List<Double> ordered, double q) {
            return ordered.get((int) Math.ceil(q * ordered.size()) - 1);
        }
    }

    private static final class Workload {
        private final JdbcTemplate jdbc;
        private final PimProposalCommands proposals;
        private final PimProposalReviews reviews;
        private final PimReleaseCommands releases;
        private final PimCatalogDiscovery discovery;
        private final JwtAuthenticationToken supplier;
        private final JwtAuthenticationToken steward;
        private final Target target;
        private final UUID evidence;
        private final List<PimProposalReviews.Request> reviewInputs = new ArrayList<>();
        private final List<UUID> publishInputs = new ArrayList<>();

        private Workload(ApplicationContext app, int cohorts) throws Exception {
            jdbc = app.getBean(JdbcTemplate.class);
            var identity = new PimJwtIdentity(ISSUER, "pim", Map.of("fixture", ActorType.MACHINE, "human", ActorType.HUMAN));
            var sender = new Actor(ISSUER, "e08-supplier", ActorType.MACHINE);
            var reviewer = new Actor(ISSUER, "e08-steward", ActorType.HUMAN);
            try (var issuer = new JourneyIdentityFixture(identity, ISSUER)) {
                supplier = issuer.authenticate("Bearer " + issuer.token("fixture", sender.subject(), java.time.Duration.ofHours(1)));
                steward = issuer.authenticate("Bearer " + issuer.token("human", reviewer.subject(), java.time.Duration.ofHours(1)));
            }

            var catalog = app.getBean(ProductLifecycleService.class);
            var schemas = app.getBean(CategorySchemaService.class);
            var id = app.getBean(CategoryRepository.class).save(CategoryNode.createRoot("E08", "Synthetic capacity", "")).getId();
            schemas.publish(id, 0, Map.of("capacity", new Definition(Type.INTEGER, "mL", true, BigDecimal.ONE, Set.of())));
            var rules = app.getBean(ComplianceRuleRepository.class);
            rules.findAll().forEach(rule -> rules.deleteById(rule.getRuleId()));
            rules.save(new ComplianceRule("E08", "E08 synthetic policy", null, 20, RuleSeverity.BLOCKING,
                    RuleScope.of(List.of("E08"), List.of(MARKET), List.of(CHANNEL)), "true", "Fixture", true));

            var draft = catalog.createDraftProduct(new CreateDraftProductCommand("E08-DRAFT", "Draft", "", id, FACTS, null));
            UUID sku = UUID.randomUUID();
            long familyVersion = catalog.addVariant(draft.getId(), variant(sku, "E08-DRAFT-SKU", false)).getVersion();
            target = new Target(draft.getId(), sku, id, familyVersion, 1, 1);
            evidence = UUID.randomUUID();
            var transaction = new TransactionTemplate(app.getBean(PlatformTransactionManager.class));
            var journal = app.getBean(PostgresProposalSubmissions.class);
            var failures = app.getBean(PimCommandFailures.class);
            var guard = app.getBean(TaxonomyReleaseReadGuard.class);
            proposals = new PimProposalCommands(identity, failures, catalog, schemas, guard, journal, transaction,
                    Set.of(new PimProposalCommands.Grant(sender, draft.getId(), sku, id, Set.of("capacity"))),
                    Set.of(new PimProposalCommands.EvidenceBinding(sender, draft.getId(), sku,
                            new Evidence(evidence, "e08-fixture", UUID.randomUUID()))));
            var subject = new PimCatalogDiscovery.Subject(draft.getId(), sku, id);
            discovery = new PimCatalogDiscovery(identity, app.getBean(ProductRepository.class), schemas,
                    app.getBean(CatalogReleaseHistory.class), journal, transaction,
                    Map.of(new PimCatalogDiscovery.Access(sender, subject),
                            new PimCatalogDiscovery.Grant(Set.of("capacity"), true, Set.of())));
            var reviewGrants = new HashMap<PimProposalReviews.Grant, PimProposalReviews.FieldPolicy>();
            var publishGrants = new HashSet<PimReleaseCommands.Grant>();
            for (int i = 0; i < cohorts; i++) {
                var proposalId = propose();
                var request = new PimProposalReviews.Request(proposalId, target, evidence, Outcome.APPROVED);
                reviewInputs.add(request);
                reviewGrants.put(new PimProposalReviews.Grant(reviewer, request),
                        new PimProposalReviews.FieldPolicy("e08-v1", Set.of("capacity")));
                String code = "E08-RELEASE-" + i;
                var family = catalog.createDraftProduct(new CreateDraftProductCommand(code, code, "", id, FACTS, null));
                UUID familyId = family.getId();
                catalog.addVariant(familyId, variant(UUID.randomUUID(), code + "-SKU", true));
                catalog.enrichProduct(familyId, Map.of("en", "Synthetic E08"), FACTS);
                catalog.approveProduct(familyId);
                publishInputs.add(familyId);
                publishGrants.add(new PimReleaseCommands.Grant(new Publisher(ISSUER, reviewer.subject()), familyId, MARKET, CHANNEL));
            }
            reviews = new PimProposalReviews(identity, failures, catalog, schemas, guard, journal, transaction, reviewGrants);
            releases = new PimReleaseCommands(identity, failures, catalog, publishGrants);
            System.out.printf("E08 fixture families=%d skus=%d seededProposals=%d schema=1 scope=VN/ONLINE%n",
                    cohorts + 1, cohorts + 1, cohorts);
        }

        private UUID propose() {
            var receipt = proposals.submit(supplier, new PimProposalCommands.Request(UUID.randomUUID(), target, evidence,
                    Map.of("capacity", AttributeValue.ofNumber(500, "mL"))));
            assertThat(receipt.status()).isEqualTo("PENDING_REVIEW");
            return receipt.id();
        }

        private void read() {
            var context = discovery.working(supplier, new PimCatalogDiscovery.Subject(
                    target.familyId(), target.skuId(), target.categoryId()));
            assertThat(context.target()).isEqualTo(target);
            assertThat(context.values().get("capacity").value().toString()).isEqualTo("350");
        }

        private void review(int cohort) {
            assertThat(reviews.decide(steward, reviewInputs.get(cohort)).outcome()).isEqualTo(Outcome.APPROVED);
        }

        private void publish(int cohort) {
            assertThat(releases.publish(steward, publishInputs.get(cohort), MARKET, CHANNEL).version()).isEqualTo(1);
        }

        private static Variant variant(UUID sku, String code, boolean active) {
            return new Variant(sku, code, code, BigDecimal.ONE, "USD",
                    new Dimensions(BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, "cm"), FACTS,
                    List.of(DigitalAsset.primaryImage("https://example.invalid/e08.png")), active);
        }
    }
}
