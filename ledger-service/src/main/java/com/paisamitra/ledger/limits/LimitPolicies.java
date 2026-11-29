package com.paisamitra.ledger.limits;

import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** Picks the {@link LimitPolicy} strategy for a tier. Every tier must have exactly one policy (checked at startup). */
@Component
public class LimitPolicies {

    private final Map<KycTier, LimitPolicy> byTier = new EnumMap<>(KycTier.class);

    public LimitPolicies(List<LimitPolicy> policies) {
        policies.forEach(p -> {
            if (byTier.put(p.tier(), p) != null) {
                throw new IllegalStateException("Two limit policies for " + p.tier());
            }
        });
        for (KycTier tier : KycTier.values()) {
            if (!byTier.containsKey(tier)) {
                throw new IllegalStateException("No limit policy for " + tier);
            }
        }
    }

    public LimitPolicy forTier(KycTier tier) {
        return byTier.get(tier);
    }
}
