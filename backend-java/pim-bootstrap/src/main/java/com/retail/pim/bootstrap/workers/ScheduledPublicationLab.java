package com.retail.pim.bootstrap.workers;

import com.retail.pim.bootstrap.workers.RecoverySkuAvailability.Target;
import com.retail.pim.shared.exceptions.DomainException;
import com.retail.pim.syndication.infrastructure.database.PostgresPublicationFeedback.Attempt;
import com.retail.pim.syndication.infrastructure.database.PostgresPublicationFeedback.Feedback;
import com.retail.pim.syndication.infrastructure.database.PostgresPublicationFeedback.Outcome;
import com.retail.pim.syndication.infrastructure.database.PostgresPublicationFeedback.Status;
import com.retail.pim.syndication.infrastructure.database.PostgresPublicationSchedule;
import com.retail.pim.syndication.infrastructure.database.PostgresPublicationSchedule.Plan;
import com.retail.pim.syndication.infrastructure.database.PostgresPublicationSchedule.State;
import com.retail.pim.syndication.infrastructure.database.PostgresPublicationSchedule.Work;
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
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Explicit lab assembly. Ingestion never calls this polling worker. */
public final class ScheduledPublicationLab {
    public interface Destination {
        Feedback send(Attempt attempt) throws NotSent;
        Optional<Feedback> lookup(UUID request);
    }

    /** The adapter can prove that this call did not cross its external effect boundary. */
    public static final class NotSent extends Exception {}

    public record Route(Destination destination, JwtAuthenticationToken reporter) {}

    private final PostgresPublicationSchedule schedules;
    private final CommercialReadinessLab readiness;
    private final ChannelPublicationLab publication;
    private final Map<String, Route> routes;
    private final JwtAuthenticationToken reader;
    private final JwtAuthenticationToken submitter;
    private final Clock clock;
    private final ExecutorService transport;

    public ScheduledPublicationLab(PostgresPublicationSchedule schedules, CommercialReadinessLab readiness,
                                   ChannelPublicationLab publication, Map<String, Route> routes,
                                   JwtAuthenticationToken reader, JwtAuthenticationToken submitter,
                                   Clock clock, ExecutorService transport) {
        this.schedules = schedules;
        this.readiness = readiness;
        this.publication = publication;
        this.routes = Map.copyOf(routes);
        this.reader = reader;
        this.submitter = submitter;
        this.clock = clock;
        this.transport = transport;
    }

    public void schedule(Plan plan) {
        requireScope(plan);
        schedules.schedule(plan);
    }

    public boolean visible(UUID request) {
        var work = schedules.find(request).orElse(null);
        if (work == null || work.state() != State.ACKNOWLEDGED || work.plan().embargo().isAfter(now())) {
            return false;
        }
        requireScope(work.plan());
        var current = readiness.current(reader, work.plan().key());
        return current.publicationReady() && work.plan().release().equals(current.releaseId())
                && request.equals(current.listingRequestId()) && current.acknowledgement() == Status.ACCEPTED;
    }

    public boolean poll() {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Poll must run outside the ingestion transaction");
        }
        var claim = schedules.claim(now());
        claim.ifPresent(this::process);
        return claim.isPresent();
    }

    private void process(Work work) {
        var plan = work.plan();
        var target = requireScope(plan);
        var route = routes.get(plan.key().destination());
        if (work.state() == State.UNCERTAIN || (work.state() == State.DISPATCHING && work.sendStarted())) {
            reconcile(work, route);
            return;
        }
        var current = readiness.current(reader, plan.key());
        if (current.releaseId() != null && !current.releaseId().equals(plan.release())) {
            finish(work, State.SUPERSEDED, "RELEASE_CHANGED", false);
            return;
        }
        if (!current.publicationReady() || !plan.release().equals(current.releaseId())) {
            finish(work, State.WITHHELD, current.reason().name(), false);
            return;
        }
        Attempt attempt;
        try {
            attempt = publication.submit(submitter, plan.key().destination(), target,
                    plan.release(), plan.version(), plan.request());
        } catch (DomainException unavailable) {
            finish(work, State.WITHHELD, "ATTEMPT_UNAVAILABLE", false);
            return;
        }
        // Registration replay deliberately skips current authority. Recheck before every transport call.
        current = readiness.current(reader, plan.key());
        if (current.releaseId() != null && !plan.release().equals(current.releaseId())) {
            finish(work, State.SUPERSEDED, "RELEASE_CHANGED", false);
            return;
        }
        if (!current.publicationReady() || !plan.release().equals(current.releaseId())) {
            finish(work, State.WITHHELD, current.reason().name(), false);
            return;
        }
        if (!schedules.beginSend(work, now())) {
            return;
        }
        try {
            complete(work, route, bounded(() -> route.destination().send(attempt)), false);
        } catch (NotSent failure) {
            finish(work, work.sends() + 1 >= 3 ? State.FAILED : State.RETRYING, "NOT_SENT", false);
        } catch (TimeoutException | RuntimeException failure) {
            finish(work, State.UNCERTAIN, "OUTCOME_UNCONFIRMED", false);
        }
    }


    private void reconcile(Work work, Route route) {
        try {
            var receipt = bounded(() -> route.destination().lookup(work.plan().request()));
            if (receipt.isPresent()) {
                complete(work, route, receipt.get(), true);
            } else {
                finish(work, State.UNCERTAIN, "RECEIPT_UNAVAILABLE", true);
            }
        } catch (NotSent | TimeoutException | RuntimeException failure) {
            finish(work, State.UNCERTAIN, "LOOKUP_UNAVAILABLE", true);
        }
    }

    private void complete(Work work, Route route, Feedback receipt, boolean checked) {
        if (!work.plan().request().equals(receipt.requestId())) {
            finish(work, State.UNCERTAIN, "RECEIPT_MISMATCH", checked);
            return;
        }
        String destination = work.plan().key().destination();
        publication.receive(route.reporter(), destination, receipt);
        var history = publication.history(reader, destination, work.plan().request()).orElseThrow();
        if (history.status() == Status.CONFLICT) {
            finish(work, State.UNCERTAIN, "RECEIPT_CONFLICT", checked);
        } else {
            finish(work, receipt.outcome() == Outcome.ACCEPTED ? State.ACKNOWLEDGED : State.FAILED,
                    receipt.reasonCode(), checked);
        }
    }

    private <T> T bounded(Callable<T> action) throws NotSent, TimeoutException {
        var pending = transport.submit(action);
        try {
            return pending.get(2, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            pending.cancel(true);
            Thread.currentThread().interrupt();
            throw new TimeoutException("Transport interrupted");
        } catch (ExecutionException failed) {
            if (failed.getCause() instanceof NotSent notSent) {
                throw notSent;
            }
            throw new IllegalStateException("Destination outcome unavailable", failed.getCause());
        } catch (TimeoutException timeout) {
            pending.cancel(true);
            throw timeout;
        }
    }

    private Target requireScope(Plan plan) {
        var target = new Target(plan.family(), plan.sku());
        if (!routes.containsKey(plan.key().destination()) || !readiness.targetFor(plan.key()).equals(target)) {
            throw new IllegalArgumentException("Schedule outside approved publication scope");
        }
        return target;
    }

    private void finish(Work work, State next, String reason, boolean checked) {
        schedules.finish(work, next, reason, now().plusSeconds(1L << Math.min(3, work.sends() + work.checks())), checked);
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(clock);
    }
}
