package com.paisamitra.ledger.journal;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;
import org.springframework.data.domain.Persistable;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** One balanced set of entries for one business event. Append-only (also enforced by a DB trigger). */
@Entity
@Immutable
@Table(name = "journals")
public class Journal implements Persistable<UUID> {

    @Id
    private UUID id;

    @Column(name = "txn_id", nullable = false)
    private UUID txnId;

    @Column(nullable = false)
    private String description;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @OneToMany(mappedBy = "journal", cascade = CascadeType.PERSIST)
    private List<JournalEntry> entries = new ArrayList<>();

    protected Journal() {
    }

    Journal(UUID txnId, String description, Instant createdAt) {
        this.id = UUID.randomUUID();
        this.txnId = txnId;
        this.description = description;
        this.createdAt = createdAt;
    }

    void addEntry(UUID accountId, long amountPaise) {
        entries.add(new JournalEntry(this, accountId, amountPaise, createdAt));
    }

    @Override
    public UUID getId() {
        return id;
    }

    @Override
    public boolean isNew() {
        return true;   // append-only: always INSERT
    }

    public UUID getTxnId() {
        return txnId;
    }

    public String getDescription() {
        return description;
    }

    public List<JournalEntry> getEntries() {
        return List.copyOf(entries);
    }
}
