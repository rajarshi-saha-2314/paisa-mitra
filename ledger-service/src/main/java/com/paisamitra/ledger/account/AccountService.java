package com.paisamitra.ledger.account;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class AccountService {

    /** Owner of platform-level accounts (BANK_SETTLEMENT, BILLER_SUSPENSE, ...), seeded by the migration. */
    public static final UUID SYSTEM_OWNER = new UUID(0L, 0L);

    private final AccountRepository accounts;

    public AccountService(AccountRepository accounts) {
        this.accounts = accounts;
    }

    /** Must run inside the caller's transaction, so the returned entity is managed and version-checked on commit. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Account getOrOpen(AccountType type, UUID ownerId) {
        return accounts.findByAccountTypeAndOwnerId(type, ownerId).orElseGet(() -> {
            accounts.insertIfAbsent(UUID.randomUUID(), type.name(), ownerId, type.normalSign(), type.allowNegative());
            return accounts.findByAccountTypeAndOwnerId(type, ownerId).orElseThrow();
        });
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Account system(AccountType type) {
        return accounts.findByAccountTypeAndOwnerId(type, SYSTEM_OWNER)
                .orElseThrow(() -> new IllegalStateException("System account missing: " + type));
    }

    /** Displayed balance, 0 if the account was never opened. */
    @Transactional(readOnly = true)
    public long displayBalance(AccountType type, UUID ownerId) {
        return accounts.findByAccountTypeAndOwnerId(type, ownerId).map(Account::displayBalance).orElse(0L);
    }
}
