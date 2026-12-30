package com.retail.pim.bootstrap;

import com.retail.pim.bootstrap.workers.CommercialReadinessLab;
import com.retail.pim.syndication.infrastructure.database.PostgresCommercialReadiness.Key;
import com.retail.pim.syndication.infrastructure.database.PostgresCommercialReadiness.Receipt;
import com.retail.pim.syndication.infrastructure.database.PostgresCommercialReadiness.Snapshot;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.Map;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/** Independent fictional ERP/OMS state and replayable messages. No Channel persistence access. */
final class SyntheticCommercialProvider {
    private final Map<Key, Snapshot> state = new HashMap<>();
    private final Clock clock;
    private boolean online = true;

    SyntheticCommercialProvider(Clock clock) {
        this.clock = clock;
    }

    Snapshot update(Key key, BigDecimal price, String currency, Integer ats) {
        var prior = state.get(key);
        var next = new Snapshot(prior == null ? 1 : prior.version() + 1, OffsetDateTime.now(clock), price, currency, ats);
        state.put(key, next);
        return next;
    }

    void setOnline(boolean online) {
        this.online = online;
    }

    Receipt send(CommercialReadinessLab channel, JwtAuthenticationToken token, Key key) {
        return replay(channel, token, key, state.get(key));
    }

    Receipt replay(CommercialReadinessLab channel, JwtAuthenticationToken token, Key key, Snapshot snapshot) {
        if (!online) {
            throw new IllegalStateException("Synthetic commercial provider offline");
        }
        return channel.receive(token, key, snapshot);
    }
}
