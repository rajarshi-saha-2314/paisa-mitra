package com.paisamitra.ledger.journal;

import com.paisamitra.common.error.ErrorCode;
import com.paisamitra.common.error.PaisaMitraException;
import com.paisamitra.ledger.account.Account;
import com.paisamitra.ledger.account.AccountType;
import com.paisamitra.ledger.journal.PostingService.Leg;
import com.paisamitra.ledger.journal.PostingService.UnbalancedJournalException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PostingServiceTest {

    @Mock JournalRepository journals;
    @Mock com.paisamitra.ledger.events.LedgerEvents events;
    private PostingService posting;
    private Account agentFloat;
    private Account wallet;

    @BeforeEach
    void setUp() {
        posting = new PostingService(journals, events, Clock.fixed(Instant.parse("2026-11-29T10:00:00Z"), ZoneOffset.UTC));
        agentFloat = new Account(UUID.randomUUID(), AccountType.AGENT_FLOAT, UUID.randomUUID(), -100_000); // Rs 1,000
        wallet = new Account(UUID.randomUUID(), AccountType.CUSTOMER_WALLET, UUID.randomUUID(), 0);
    }

    @Test
    void cashInMovesFloatToWalletAndWritesABalancedJournal() {
        when(journals.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Journal journal = posting.post(UUID.randomUUID(), "Cash-in", List.of(
                new Leg(agentFloat, +50_000), new Leg(wallet, -50_000)));

        assertThat(agentFloat.displayBalance()).isEqualTo(50_000);
        assertThat(wallet.displayBalance()).isEqualTo(50_000);
        assertThat(journal.getEntries()).hasSize(2);
        assertThat(journal.getEntries().stream().mapToLong(JournalEntry::getAmountPaise).sum()).isZero();
    }

    @Test
    void unbalancedJournalIsRejectedAndNothingChanges() {
        assertThatThrownBy(() -> posting.post(UUID.randomUUID(), "bad", List.of(
                new Leg(agentFloat, +50_000), new Leg(wallet, -40_000))))
                .isInstanceOf(UnbalancedJournalException.class).hasMessageContaining("10000");
        assertThat(agentFloat.displayBalance()).isEqualTo(100_000);
        verify(journals, never()).save(any());
    }

    @Test
    void zeroAmountAndSingleLegJournalsAreRejected() {
        assertThatThrownBy(() -> posting.post(UUID.randomUUID(), "x", List.of(new Leg(wallet, 0), new Leg(agentFloat, 0))))
                .isInstanceOf(UnbalancedJournalException.class);
        assertThatThrownBy(() -> posting.post(UUID.randomUUID(), "x", List.of(new Leg(wallet, 1))))
                .isInstanceOf(UnbalancedJournalException.class);
    }

    @Test
    void overdraftOnAnyLegLeavesEveryBalanceUntouched() {
        assertThatThrownBy(() -> posting.post(UUID.randomUUID(), "Cash-in", List.of(
                new Leg(agentFloat, +150_000), new Leg(wallet, -150_000))))   // float only has Rs 1,000
                .isInstanceOfSatisfying(PaisaMitraException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.INSUFFICIENT_FLOAT));
        assertThat(agentFloat.displayBalance()).isEqualTo(100_000);
        assertThat(wallet.displayBalance()).isZero();
        verify(journals, never()).save(any());
    }
}
