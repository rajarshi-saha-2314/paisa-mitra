package com.paisamitra.common.error;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * The one business exception type every service throws for expected failures.
 * Each service's exception handler maps it to a Problem Details response using {@link #code()},
 * and copies {@link #properties()} into extra response fields (e.g. {@code attemptsRemaining}).
 */
public class PaisaMitraException extends RuntimeException {

    private final ErrorCode code;
    private final Map<String, Object> properties;

    public PaisaMitraException(ErrorCode code, String detail) {
        this(code, detail, Map.of());
    }

    public PaisaMitraException(ErrorCode code, String detail, Map<String, Object> properties) {
        super(detail);
        this.code = Objects.requireNonNull(code, "code");
        this.properties = Collections.unmodifiableMap(new LinkedHashMap<>(properties));
    }

    public ErrorCode code() {
        return code;
    }

    /** Extra machine-readable fields for the error response. Never put secrets here. */
    public Map<String, Object> properties() {
        return properties;
    }
}
