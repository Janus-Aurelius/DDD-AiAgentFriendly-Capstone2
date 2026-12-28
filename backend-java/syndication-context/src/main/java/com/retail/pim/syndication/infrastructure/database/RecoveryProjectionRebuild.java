package com.retail.pim.syndication.infrastructure.database;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.retail.pim.catalog.application.facades.CatalogRecoveryJournal;
import com.retail.pim.catalog.application.facades.CatalogRecoveryJournal.Entry;
import com.retail.pim.shared.exceptions.DomainException;
import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** Internal operator command for rebuilding one family from the retained Catalog journal. */
@Component
public class RecoveryProjectionRebuild {
    public record Receipt(UUID id, long checkpoint, long through) {}
    private record Effect(RecoveryChannelInbox.Fact fact, String envelope) {}

    private final CatalogRecoveryJournal source;
    private final RecoveryChannelInbox inbox;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final TransactionTemplate transactions;

    public RecoveryProjectionRebuild(CatalogRecoveryJournal source, RecoveryChannelInbox inbox, JdbcTemplate jdbc,
                                     ObjectMapper json, PlatformTransactionManager manager) {
        this.source = source;
        this.inbox = inbox;
        this.jdbc = jdbc;
        this.json = json;
        transactions = new TransactionTemplate(manager);
        transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public Receipt rebuild(UUID family, long watermark) {
        if (family == null || watermark < 0) {
            throw rejected();
        }
        var snapshot = transactions.execute(status -> source.capture(family));
        if (snapshot.head() == 0 || watermark > snapshot.head() || snapshot.entries().size() != snapshot.head()) {
            throw rejected();
        }

        var prefix = snapshot.entries().subList(0, Math.toIntExact(watermark));
        var shadow = new HashMap<String, Effect>();
        var ids = new HashSet<UUID>();
        apply(family, prefix, 0, shadow, ids);
        return transactions.execute(status -> cutover(family, watermark, prefix, shadow, ids));
    }

    private Receipt cutover(UUID family, long watermark, List<Entry> checkpoint, HashMap<String, Effect> shadow,
                            HashSet<UUID> ids) {
        jdbc.update("INSERT INTO syndication.recovery_cursor (family_id) VALUES (?) ON CONFLICT DO NOTHING", family);
        long active = jdbc.queryForObject("""
                SELECT last_sequence FROM syndication.recovery_cursor WHERE family_id = ? FOR UPDATE
                """, Long.class, family);
        var history = source.capture(family);
        if (history.head() < active || history.head() < watermark || history.entries().size() != history.head()
                || !history.entries().subList(0, checkpoint.size()).equals(checkpoint)) {
            throw rejected();
        }
        apply(family, history.entries().subList(checkpoint.size(), history.entries().size()),
                watermark, shadow, ids);
        reconcile(family, history.entries());

        jdbc.update("DELETE FROM syndication.recovery_effect WHERE family_id = ?", family);
        for (var effect : shadow.values()) {
            jdbc.update("""
                    INSERT INTO syndication.recovery_effect (family_id, effect_key, envelope) VALUES (?, ?, ?::jsonb)
                    """, family, effect.fact().effectKey(), effect.envelope());
        }
        jdbc.update("UPDATE syndication.recovery_cursor SET last_sequence = ? WHERE family_id = ?", history.head(), family);
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO syndication.recovery_rebuild (id, family_id, checkpoint_sequence, rebuilt_through)
                VALUES (?, ?, ?, ?)
                """, id, family, watermark, history.head());
        return new Receipt(id, watermark, history.head());
    }

    private void apply(UUID family, List<Entry> entries, long sequence, HashMap<String, Effect> shadow, HashSet<UUID> ids) {
        for (Entry entry : entries) {
            try {
                var fact = inbox.parse(family.toString(), entry.envelope());
                var previous = shadow.get(fact.effectKey());
                if (entry.sequence() != ++sequence || fact.sequence() != sequence || !entry.id().equals(fact.id())
                        || !ids.add(fact.id()) || (previous != null && !RecoveryChannelInbox.isNewer(fact, previous.fact()))) {
                    throw rejected();
                }
                shadow.put(fact.effectKey(), new Effect(fact, entry.envelope()));
            } catch (JsonProcessingException | IllegalArgumentException | java.time.format.DateTimeParseException invalid) {
                throw rejected();
            }
        }
    }

    private void reconcile(UUID family, List<Entry> authoritative) {
        var existing = jdbc.query("""
                SELECT event_id, sequence, envelope::text FROM syndication.recovery_inbox WHERE family_id = ?
                """, (row, index) -> new Entry(row.getObject(1, UUID.class), row.getLong(2), row.getString(3)), family);
        for (Entry local : existing) {
            if (local.sequence() < 1 || local.sequence() > authoritative.size()
                    || !local.equals(authoritative.get(Math.toIntExact(local.sequence() - 1)))) {
                throw rejected();
            }
        }
        var present = existing.stream().map(Entry::id).collect(java.util.stream.Collectors.toSet());
        for (Entry entry : authoritative) {
            if (!present.contains(entry.id())) {
                jdbc.update("""
                        INSERT INTO syndication.recovery_inbox (event_id, family_id, sequence, envelope)
                        VALUES (?, ?, ?, ?::jsonb)
                        """, entry.id(), family, entry.sequence(), entry.envelope());
            }
        }
        jdbc.query("""
                SELECT partition_id, broker_offset, envelope FROM syndication.recovery_quarantine
                WHERE family_id = ? AND reason = 'GAP' AND resolved_at IS NULL
                """, row -> {
                    try {
                        var snapshot = json.readTree(row.getBytes("envelope"));
                        long seq = snapshot.path("sequence").asLong();
                        if (seq > 0 && seq <= authoritative.size()
                                && snapshot.equals(json.readTree(authoritative.get(Math.toIntExact(seq - 1)).envelope()))) {
                            jdbc.update("""
                                    UPDATE syndication.recovery_quarantine SET resolved_at = clock_timestamp()
                                    WHERE partition_id = ? AND broker_offset = ?
                                    """, row.getInt("partition_id"), row.getLong("broker_offset"));
                        }
                    } catch (IOException invalid) {
                        throw rejected();
                    }
                }, family);
    }

    private static DomainException rejected() {
        return new DomainException("Recovery rebuild cannot reconcile the authoritative family stream");
    }
}
