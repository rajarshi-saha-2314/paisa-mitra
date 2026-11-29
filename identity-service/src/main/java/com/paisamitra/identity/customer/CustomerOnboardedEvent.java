package com.paisamitra.identity.customer;

import java.util.UUID;

/** Published inside the onboarding transaction; handled only after that transaction commits. */
public record CustomerOnboardedEvent(UUID customerId) {
}
