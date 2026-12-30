package com.retail.pim.bootstrap.workers;

import com.retail.pim.bootstrap.security.PimJwtIdentity;
import com.retail.pim.bootstrap.security.PimJwtIdentity.Actor;
import com.retail.pim.bootstrap.security.PimJwtIdentity.ActorType;
import com.retail.pim.catalog.application.facades.CatalogHoldTargetFacts;
import com.retail.pim.compliance.domain.repository.ScopedHoldRepository;
import com.retail.pim.shared.exceptions.DomainException;
import com.retail.pim.syndication.infrastructure.database.PostgresPublicationFeedback;
import com.retail.pim.syndication.infrastructure.database.PostgresPublicationFeedback.Attempt;
import com.retail.pim.syndication.infrastructure.database.PostgresWithdrawal;
import com.retail.pim.syndication.infrastructure.database.PostgresWithdrawal.State;
import com.retail.pim.syndication.infrastructure.database.PostgresWithdrawal.Work;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Lab-only consumer of committed holds. The destination must atomically compare its own listing identity. */
public final class PublicationWithdrawalLab {
    public record Listing(UUID id, Attempt publication) {}
    public record Report(UUID withdrawal, UUID listing, UUID evidence, State state) {}
    public interface Destination {
        Optional<Listing> lookup(Attempt publication);
        Report withdrawIfExact(UUID withdrawal, Listing expected);
        Optional<Report> receipt(UUID withdrawal);
    }
    public record Route(Actor operator, Destination destination) {}

    private final PimJwtIdentity identity;
    private final CatalogHoldTargetFacts catalog;
    private final ScopedHoldRepository holds;
    private final PostgresPublicationFeedback publications;
    private final PostgresWithdrawal withdrawals;
    private final TransactionTemplate transactions;
    private final Map<String, Route> routes;
    private final Clock clock;
    private final ExecutorService transport;

    public PublicationWithdrawalLab(PimJwtIdentity identity, CatalogHoldTargetFacts catalog, ScopedHoldRepository holds,
                                    PostgresPublicationFeedback publications, PostgresWithdrawal withdrawals,
                                    PlatformTransactionManager manager, Map<String, Route> routes,
                                    Clock clock, ExecutorService transport) {
        this.identity = identity;
        this.catalog = catalog;
        this.holds = holds;
        this.publications = publications;
        this.withdrawals = withdrawals;
        this.transactions = new TransactionTemplate(manager);
        transactions.setTimeout(3);
        this.routes = Map.copyOf(routes);
        this.clock = clock;
        this.transport = transport;
    }

    public UUID request(JwtAuthenticationToken token, String destination, UUID publication, UUID hold, long version) {
        var route = destination == null ? null : routes.get(destination);
        if (token == null || !token.isAuthenticated() || route == null) {
            throw denied();
        }
        var actor = identity.actor(token.getToken());
        if (actor.type() != ActorType.MACHINE || !actor.equals(route.operator())
                || !actor.issuer().equals(token.getToken().getClaimAsString("iss"))) {
            throw denied();
        }
        return transactions.execute(status -> {
            var attempt = publications.attempt(destination, publication).orElseThrow(PublicationWithdrawalLab::denied);
            if (!applicable(attempt, hold, version)) {
                throw denied();
            }
            return withdrawals.request(destination, publication, hold, version, now());
        });
    }

    public boolean poll() {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Withdrawal polling must run outside the ingestion transaction");
        }
        var work = transactions.execute(status -> withdrawals.claim(now()));
        work.ifPresent(this::process);
        return work.isPresent();
    }

    private void process(Work work) {
        var destination = routes.get(work.destination()).destination();
        var attempt = publications.attempt(work.destination(), work.publication())
                .orElseThrow(() -> new DomainException("Publication history unavailable"));
        try {
            if (work.listing() != null) {
                var report = bounded(() -> destination.receipt(work.id()));
                if (report.isPresent()) {
                    record(work, work.listing(), report.get());
                } else {
                    finish(work, State.UNKNOWN, null);
                }
                return;
            }
            if (!Boolean.TRUE.equals(transactions.execute(status -> applicable(attempt, work.hold(), work.holdVersion())))) {
                finish(work, State.SUPERSEDED, null);
                return;
            }
            var listing = bounded(() -> destination.lookup(attempt)).filter(value -> attempt.equals(value.publication()));
            if (listing.isEmpty()) {
                finish(work, State.RETRYING, null);
                return;
            }
            var exact = listing.get();
            boolean pinned = Boolean.TRUE.equals(transactions.execute(status ->
                    applicable(attempt, work.hold(), work.holdVersion()) && withdrawals.pin(work, exact.id(), now())));
            if (pinned) {
                record(work, exact.id(), bounded(() -> destination.withdrawIfExact(work.id(), exact)));
            } else {
                finish(work, State.SUPERSEDED, null);
            }
        } catch (TimeoutException | IllegalStateException unavailable) {
            finish(work, State.UNKNOWN, null);
        }
    }

    private boolean applicable(Attempt attempt, UUID holdId, long version) {
        if (holdId == null || !catalog.lockFamily(attempt.family())) {
            return false;
        }
        return holds.lock(holdId).filter(hold -> hold.clearance() == null && hold.version() == version)
                .map(hold -> hold.scope()).filter(scope -> scope.familyId().equals(attempt.family())
                        && (scope.skuId() == null || scope.skuId().equals(attempt.sku()))
                        && scope.lot() == null
                        && (scope.market() == null || scope.market().equals(attempt.market()))
                        && (scope.channel() == null || scope.channel().equals(attempt.channel())))
                .isPresent();
    }

    private void record(Work work, UUID listing, Report report) {
        if (report == null || !work.id().equals(report.withdrawal()) || !listing.equals(report.listing())
                || report.evidence() == null || (report.state() != State.CONFIRMED
                && report.state() != State.PENDING && report.state() != State.REJECTED)) {
            finish(work, State.UNKNOWN, null);
        } else {
            finish(work, report.state(), report.evidence());
        }
    }

    private void finish(Work work, State state, UUID evidence) {
        transactions.executeWithoutResult(status -> withdrawals.finish(work, state, evidence, now().plusSeconds(2)));
    }

    private <T> T bounded(Callable<T> action) throws TimeoutException {
        var future = transport.submit(action);
        try {
            return future.get(2, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            throw new TimeoutException("Withdrawal transport interrupted");
        } catch (ExecutionException failed) {
            throw new IllegalStateException("Withdrawal transport outcome unavailable", failed.getCause());
        } catch (TimeoutException timeout) {
            future.cancel(true);
            throw timeout;
        }
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(clock);
    }

    private static AccessDeniedException denied() {
        return new AccessDeniedException("Withdrawal operation is not permitted");
    }
}
