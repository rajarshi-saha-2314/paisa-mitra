package com.paisamitra.identity.customer;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface CustomerProfileRepository extends JpaRepository<CustomerProfile, UUID> {

    /** Fetches the account in the same query (avoids a lazy-load round trip for every lookup). */
    @EntityGraph(attributePaths = "account")
    Optional<CustomerProfile> findWithAccountByUserId(UUID userId);

    @EntityGraph(attributePaths = "account")
    Optional<CustomerProfile> findByAccountLoginId(String loginId);
}
