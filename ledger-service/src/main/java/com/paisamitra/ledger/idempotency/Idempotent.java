package com.paisamitra.ledger.idempotency;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a money-moving endpoint: requires an {@code Idempotency-Key} header and guarantees that retries with
 * the same key run the business logic at most once (see {@link IdempotencyAspect}).
 * The annotated method must return {@code ResponseEntity<?>}.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface Idempotent {
}
