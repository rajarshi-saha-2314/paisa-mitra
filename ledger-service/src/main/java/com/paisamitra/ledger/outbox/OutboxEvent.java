package com.paisamitra.ledger.outbox;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.springframework.data.domain.Persistable;

import java.time.Instant;
import java.util.UUID;

/** A message waiting to be published, written in the same DB transaction as the change it announces. */
@Entity
@Table(name = "outbox")
public class OutboxEvent implements Persistable<UUID> {

    @Id
    private UUID id;

    @Column(name = "aggregate_id", nullable = false, updatable = false)
    private UUID aggregateId;

    @Column(nullable = false, updatable = false)
    private String destination;

    @Column(name = "type_id", nullable = false, updatable = false)
    private String typeId;

    @Column(nullable = false, updatable = false)
    private String payload;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "published_at")
    private Instant publishedAt;

    protected OutboxEvent() {
    }

    OutboxEvent(UUID aggregateId, String destination, String typeId, String payload, Instant createdAt) {
        this.id = UUID.randomUUID();
        this.aggregateId = aggregateId;
        this.destination = destination;
        this.typeId = typeId;
        this.payload = payload;
        this.createdAt = createdAt;
    }

    void markPublished(Instant at) {
        this.publishedAt = at;
    }

    @Override
    public UUID getId() {
        return id;
    }

    /**
     * We assign the UUID ourselves, so Spring Data can't infer "new" from a null id. Standard pattern: an instance
     * is new until it has been loaded from the database (@PostLoad), so save() always INSERTs fresh events.
     */
    @Override
    public boolean isNew() {
        return !loaded;
    }

    @jakarta.persistence.Transient
    private boolean loaded;

    @jakarta.persistence.PostLoad
    void onLoad() {
        loaded = true;
    }

    public UUID getAggregateId() {
        return aggregateId;
    }

    public String getDestination() {
        return destination;
    }

    public String getTypeId() {
        return typeId;
    }

    public String getPayload() {
        return payload;
    }

    public Instant getPublishedAt() {
        return publishedAt;
    }
}
