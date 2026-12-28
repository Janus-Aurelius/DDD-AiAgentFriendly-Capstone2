package com.retail.pim.catalog.application.ports;

import com.retail.pim.catalog.domain.valueobjects.AttributeValue;
import java.util.Map;
import java.util.UUID;

public interface ScopedPolicyPort {
    enum Kind { REVISION, RELEASE }
    enum Outcome { PASS, BLOCKED, UNAVAILABLE }

    record Request(Kind kind, UUID familyId, UUID subjectId, UUID categoryId, long contentVersion,
                   UUID skuId, Long skuVersion, String market, String channel, Map<String, AttributeValue> attributes) {
        public Request {
            attributes = Map.copyOf(attributes);
        }
    }

    record Decision(UUID id, Outcome outcome, Long schemaVersion) {
        public Decision(UUID id, Outcome outcome) {
            this(id, outcome, null);
        }
    }

    Decision assess(Request request);

    default Decision assessForReleaseCommit(Request request) {
        return new Decision(null, Outcome.UNAVAILABLE);
    }
}
