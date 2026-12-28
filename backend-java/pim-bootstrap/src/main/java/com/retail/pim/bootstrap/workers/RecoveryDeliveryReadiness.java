package com.retail.pim.bootstrap.workers;

import com.retail.pim.syndication.infrastructure.database.RecoveryChannelInbox;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.DescribeTopicsOptions;
import org.springframework.dao.DataAccessException;

import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Dependency readiness for the opt-in relay, independent of packaged HTTP health. */
public final class RecoveryDeliveryReadiness {
    public enum Status { READY, DATABASE_UNAVAILABLE, BROKER_UNAVAILABLE }

    private final RecoveryDeliveryStatus delivery;
    private final Admin broker;

    public RecoveryDeliveryReadiness(RecoveryDeliveryStatus delivery, Admin broker) {
        this.delivery = delivery;
        this.broker = broker;
    }

    public Status check() {
        try {
            delivery.inspect();
        } catch (DataAccessException unavailable) {
            return Status.DATABASE_UNAVAILABLE;
        }
        try {
            var topic = broker.describeTopics(List.of(RecoveryChannelInbox.TOPIC),
                            new DescribeTopicsOptions().timeoutMs(1500))
                    .allTopicNames().get(2, TimeUnit.SECONDS).get(RecoveryChannelInbox.TOPIC);
            return !topic.partitions().isEmpty() && topic.partitions().stream()
                    .allMatch(partition -> partition.leader() != null && !partition.leader().isEmpty())
                    ? Status.READY : Status.BROKER_UNAVAILABLE;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return Status.BROKER_UNAVAILABLE;
        } catch (ExecutionException | TimeoutException unavailable) {
            return Status.BROKER_UNAVAILABLE;
        }
    }
}
