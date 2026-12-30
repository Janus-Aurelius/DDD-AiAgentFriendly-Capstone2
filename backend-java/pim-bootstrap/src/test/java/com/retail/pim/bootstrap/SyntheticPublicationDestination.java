package com.retail.pim.bootstrap;

import com.retail.pim.bootstrap.workers.ScheduledPublicationLab;
import com.retail.pim.bootstrap.workers.PublicationWithdrawalLab;
import com.retail.pim.syndication.infrastructure.database.PostgresWithdrawal.State;
import com.retail.pim.bootstrap.workers.PublicationWithdrawalLab.Listing;
import com.retail.pim.bootstrap.workers.PublicationWithdrawalLab.Report;
import com.retail.pim.syndication.infrastructure.database.PostgresPublicationFeedback.Attempt;
import com.retail.pim.syndication.infrastructure.database.PostgresPublicationFeedback.Feedback;
import com.retail.pim.syndication.infrastructure.database.PostgresPublicationFeedback.Outcome;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

final class SyntheticPublicationDestination implements ScheduledPublicationLab.Destination, PublicationWithdrawalLab.Destination {
    private final ConcurrentHashMap<UUID, Feedback> receipts = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, Listing> listings = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, Report> withdrawals = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, Listing> pendingWithdrawals = new ConcurrentHashMap<>();
    volatile boolean pendingWithdrawal;
    volatile long lookupDelayMs;
    volatile boolean rejectWithdrawal;
    volatile boolean loseWithdrawalResponse;
    private final UUID evidence;
    private final Clock clock;
    volatile Outcome outcome = Outcome.ACCEPTED;
    volatile boolean loseResponse;
    volatile boolean offline;
    volatile Runnable afterEffect = () -> {};

    SyntheticPublicationDestination(UUID evidence, Clock clock) {
        this.evidence = evidence;
        this.clock = clock;
    }

    @Override
    public Feedback send(Attempt attempt) throws ScheduledPublicationLab.NotSent {
        if (offline) {
            throw new ScheduledPublicationLab.NotSent();
        }
        var feedback = receipts.computeIfAbsent(attempt.requestId(),
                request -> {
                    if (outcome == Outcome.ACCEPTED) {
                        listings.put(attempt.sku(), new Listing(UUID.randomUUID(), attempt));
                    }
                    return ChannelPublicationLabIT.feedback(request, outcome, evidence, OffsetDateTime.now(clock));
                });
        afterEffect.run();
        if (loseResponse) {
            throw new IllegalStateException("Synthetic response lost");
        }
        return feedback;
    }

    @Override
    public Optional<Feedback> lookup(UUID request) {
        return Optional.ofNullable(receipts.get(request));
    }

    @Override
    public Optional<Listing> lookup(Attempt publication) {
        try {
            Thread.sleep(lookupDelayMs);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Synthetic lookup interrupted", interrupted);
        }
        return Optional.ofNullable(listings.get(publication.sku()))
                .filter(listing -> listing.publication().equals(publication));
    }

    @Override
    public Report withdrawIfExact(UUID withdrawal, Listing expected) {
        if (pendingWithdrawal) {
            pendingWithdrawals.putIfAbsent(withdrawal, expected);
            return new Report(withdrawal, expected.id(), withdrawal, State.PENDING);
        }
        var report = withdrawals.computeIfAbsent(withdrawal, id -> {
            boolean removed = !rejectWithdrawal && listings.remove(expected.publication().sku(), expected);
            return new Report(id, expected.id(), UUID.randomUUID(), removed ? State.CONFIRMED : State.REJECTED);
        });
        if (loseWithdrawalResponse) {
            throw new IllegalStateException("Synthetic withdrawal response lost");
        }
        return report;
    }

    @Override
    public Optional<Report> receipt(UUID withdrawal) {
        var pending = pendingWithdrawals.get(withdrawal);
        if (pending != null && !pendingWithdrawal) {
            var report = withdrawIfExact(withdrawal, pending);
            pendingWithdrawals.remove(withdrawal, pending);
            return Optional.of(report);
        }
        return Optional.ofNullable(withdrawals.get(withdrawal));
    }

    int effects() {
        return receipts.size();
    }
}
