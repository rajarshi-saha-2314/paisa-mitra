package com.paisamitra.ledger.account;

import com.paisamitra.common.dto.Money;
import com.paisamitra.common.error.PaisaMitraException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.util.Map;
import java.util.UUID;

/**
 * A ledger account with a running signed balance.
 *
 * <p>The balance is a cached sum of this account's journal entries (ZeroSumInvariantIT checks they agree).
 * {@code @Version} is the overdraft guard: two transactions that both read balance 1000 and both debit it
 * produce two UPDATE ... WHERE version = 7; only one matches, the other gets an optimistic-lock failure and
 * is retried against the NEW balance, where the overdraft check then fails properly.
 */
@Entity
@Table(name = "accounts")
public class Account {

    @Id
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(name = "account_type", nullable = false, updatable = false)
    private AccountType accountType;

    @Column(name = "owner_id", nullable = false, updatable = false)
    private UUID ownerId;

    @Column(name = "normal_sign", nullable = false, updatable = false)
    private short normalSign;

    @Column(name = "balance_paise", nullable = false)
    private long balancePaise;

    @Column(name = "allow_negative", nullable = false, updatable = false)
    private boolean allowNegative;

    @Version
    private Long version;

    protected Account() {
    }

    /** Test/factory constructor; production accounts are created by {@link AccountService#getOrOpen}. */
    public Account(UUID id, AccountType type, UUID ownerId, long balancePaise) {
        this.id = id;
        this.accountType = type;
        this.ownerId = ownerId;
        this.normalSign = (short) type.normalSign();
        this.allowNegative = type.allowNegative();
        this.balancePaise = balancePaise;
    }

    /** Balance as a person reads it: a wallet holding Rs 500 shows +50000 whatever its normal side. */
    public long displayBalance() {
        return balancePaise * normalSign;
    }

    /**
     * Applies one signed entry (debit +, credit -). Refuses to take a non-negative account below zero.
     * Math.addExact: an overflow throws instead of silently wrapping a balance negative.
     */
    public void post(long signedAmountPaise) {
        this.balancePaise = balanceAfter(signedAmountPaise);
    }

    /** Throws (without changing anything) if this entry would overdraw the account. */
    public void requireCanPost(long signedAmountPaise) {
        balanceAfter(signedAmountPaise);
    }

    private long balanceAfter(long signedAmountPaise) {
        long newBalance = Math.addExact(balancePaise, signedAmountPaise);
        if (!allowNegative && newBalance * normalSign < 0) {
            throw new PaisaMitraException(accountType.insufficientFundsCode(),
                    "Not enough funds: available " + Money.formatRupees(displayBalance()),
                    Map.of("availablePaise", displayBalance()));
        }
        return newBalance;
    }

    public UUID getId() {
        return id;
    }

    public AccountType getAccountType() {
        return accountType;
    }

    public UUID getOwnerId() {
        return ownerId;
    }

    public long getBalancePaise() {
        return balancePaise;
    }
}
