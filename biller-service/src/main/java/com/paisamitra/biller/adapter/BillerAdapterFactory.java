package com.paisamitra.biller.adapter;

import com.paisamitra.common.events.BillerType;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** Factory pattern: resolves the adapter for a biller type. Fails at startup if a type has no adapter. */
@Component
public class BillerAdapterFactory {

    private final Map<BillerType, BillerAdapter> adapters = new EnumMap<>(BillerType.class);

    public BillerAdapterFactory(List<BillerAdapter> all) {
        all.forEach(a -> {
            if (adapters.put(a.type(), a) != null) {
                throw new IllegalStateException("Two adapters for " + a.type());
            }
        });
        for (BillerType t : BillerType.values()) {
            if (!adapters.containsKey(t)) {
                throw new IllegalStateException("No adapter for " + t);
            }
        }
    }

    public BillerAdapter forType(BillerType type) {
        return adapters.get(type);
    }
}
