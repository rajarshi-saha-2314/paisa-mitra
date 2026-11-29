package com.paisamitra.ledger.account;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface AccountRepository extends JpaRepository<Account, UUID> {

    Optional<Account> findByAccountTypeAndOwnerId(AccountType accountType, UUID ownerId);

    /**
     * Creates the account only if it doesn't exist yet. ON CONFLICT DO NOTHING makes two concurrent "first
     * cash-in for this customer" requests safe: one inserts, the other no-ops, and both then read the same row.
     */
    @Modifying(flushAutomatically = true)
    @Query(value = """
            insert into accounts (id, account_type, owner_id, normal_sign, allow_negative)
            values (:id, :type, :owner, :normalSign, :allowNegative)
            on conflict (account_type, owner_id) do nothing
            """, nativeQuery = true)
    int insertIfAbsent(@Param("id") UUID id, @Param("type") String type, @Param("owner") UUID owner,
                       @Param("normalSign") int normalSign, @Param("allowNegative") boolean allowNegative);
}
