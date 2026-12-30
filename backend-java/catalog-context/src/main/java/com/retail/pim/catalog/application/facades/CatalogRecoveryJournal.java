package com.retail.pim.catalog.application.facades;

import java.util.List;
import java.util.UUID;

/** Committed v1 history owned by Catalog, including facts pending delivery. */
public interface CatalogRecoveryJournal {
    record Entry(UUID id, long sequence, String envelope) {}

    record History(long head, List<Entry> entries) {
        public History {
            entries = List.copyOf(entries);
        }
    }

    long currentSequence(UUID familyId);

    History capture(UUID familyId);
}
