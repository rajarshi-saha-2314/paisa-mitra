package com.paisamitra.ledger.journal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;
import org.springframework.data.domain.Persistable;

import java.time.Instant;
import java.util.UUID;

/** A single signed posting: debit = positive paise, credit = negative paise. */
@Entity
@Immutable
@Table(name = "journal_entries")
public class JournalEntry implements Persistable<UUID> {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "journal_id")
    private Journal journal;

    @Column(name = "account_id", nullable = false)
    private UUID accountId;

    @Column(name = "amount_paise", nullable = false)
    private long amountPaise;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected JournalEntry() {
    }

    JournalEntry(Journal journal, UUID accountId, long amountPaise, Instant createdAt) {
        this.id = UUID.randomUUID();
        this.journal = journal;
        this.accountId = accountId;
        this.amountPaise = amountPaise;
        this.createdAt = createdAt;
    }

    @Override
    public UUID getId() {
        return id;
    }

    @Override
    public boolean isNew() {
        return true;
    }

    public UUID getAccountId() {
        return accountId;
    }

    public long getAmountPaise() {
        return amountPaise;
    }
}
