package com.paisamitra.ledger.journal;

import com.paisamitra.ledger.account.Account;
import com.paisamitra.ledger.account.AccountType;
import com.paisamitra.ledger.events.LedgerEvents;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * The ONLY way money moves: writes a journal whose entries sum to exactly zero and applies each entry to its
 * account's balance. Layer 1 of 3 for "every journal balances" (then the deferred DB trigger, then
 * ZeroSumInvariantIT).
 */
@Service
public class PostingService {

    private final JournalRepository journals;
    private final LedgerEvents events;
    private final Clock clock;

    public PostingService(JournalRepository journals, LedgerEvents events, Clock clock) {
        this.journals = journals;
        this.events = events;
        this.clock = clock;
    }

    /** One side of a journal: a managed account and a signed amount (debit +, credit -). */
    public record Leg(Account account, long amountPaise) {
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Journal post(UUID txnId, String description, List<Leg> legs) {
        validateBalanced(legs);

        // All-or-nothing even in memory: check EVERY leg before touching ANY balance.
        legs.forEach(leg -> leg.account().requireCanPost(leg.amountPaise()));   // INSUFFICIENT_FLOAT / BALANCE

        Journal journal = new Journal(txnId, description, clock.instant());
        // Fixed order (by account id): together with hibernate.order_updates, concurrent transactions lock
        // the same rows in the same order, so they wait for each other instead of deadlocking.
        legs.stream()
                .sorted(Comparator.comparing(leg -> leg.account().getId()))
                .forEach(leg -> {
                    long before = leg.account().displayBalance();
                    leg.account().post(leg.amountPaise());
                    journal.addEntry(leg.account().getId(), leg.amountPaise());
                    if (leg.account().getAccountType() == AccountType.AGENT_FLOAT) {
                        events.agentFloatChanged(leg.account().getOwnerId(), txnId, before,
                                leg.account().displayBalance());
                    }
                });
        return journals.save(journal);
    }

    static void validateBalanced(List<Leg> legs) {
        if (legs == null || legs.size() < 2) {
            throw new UnbalancedJournalException("A journal needs at least two entries");
        }
        long sum = 0;
        for (Leg leg : legs) {
            if (leg.amountPaise() == 0) {
                throw new UnbalancedJournalException("Zero-amount entries are not allowed");
            }
            sum = Math.addExact(sum, leg.amountPaise());
        }
        if (sum != 0) {
            throw new UnbalancedJournalException("Journal entries sum to " + sum + " paise, expected 0");
        }
    }

    /** A programming error, never a user error: it surfaces as a 500 and nothing is written. */
    public static class UnbalancedJournalException extends IllegalStateException {
        public UnbalancedJournalException(String message) {
            super(message);
        }
    }
}
