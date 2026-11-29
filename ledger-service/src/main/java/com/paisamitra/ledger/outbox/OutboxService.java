package com.paisamitra.ledger.outbox;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.util.UUID;

/**
 * Transactional outbox, write side. MANDATORY propagation: callers MUST already be inside the transaction that
 * moves the money, so the message and the money movement commit (or roll back) together.
 */
@Service
public class OutboxService {

    private final OutboxRepository outbox;
    private final JsonMapper json;
    private final Clock clock;

    public OutboxService(OutboxRepository outbox, JsonMapper json, Clock clock) {
        this.outbox = outbox;
        this.json = json;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueue(String destination, String typeId, UUID aggregateId, Object message) {
        outbox.save(new OutboxEvent(aggregateId, destination, typeId, json.writeValueAsString(message), clock.instant()));
    }
}
