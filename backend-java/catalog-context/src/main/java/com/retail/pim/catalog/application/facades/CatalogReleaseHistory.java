package com.retail.pim.catalog.application.facades;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Optional;
import java.util.UUID;

/** Internal historical reads. Availability is evaluated separately against current restrictions. */
public interface CatalogReleaseHistory {
    record Release(UUID id, UUID familyId, long version, UUID categoryId, long schemaVersion,
                   String market, String channel, String publisherIssuer, String publisherSubject,
                   JsonNode payload) {
        public Release {
            payload = payload.deepCopy();
        }

        @Override
        public JsonNode payload() {
            return payload.deepCopy();
        }
    }

    Optional<Release> current(UUID familyId, String market, String channel);

    Optional<Release> find(UUID familyId, long version);
}
