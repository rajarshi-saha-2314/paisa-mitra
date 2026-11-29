package com.paisamitra.mockbiller.api;

import com.paisamitra.mockbiller.engine.BillerEngine;
import com.paisamitra.mockbiller.engine.BillerEngine.Outcome;
import com.paisamitra.mockbiller.engine.BillerEngine.Respond;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Three billers, three dialects (as in real life), which is exactly why biller-service needs ADAPTERS:
 * <ul>
 *   <li>electricity: {@code {consumerNumber, amountPaise, clientRef}} → {@code {status, billerRef, message}}</li>
 *   <li>dth: {@code {subscriberId, amount: "199.00" (rupees!), requestId}} → {@code {result: OK|REJECTED, dthTxnId, reason}}</li>
 *   <li>recharge: {@code {mobile, amountPaise, txnRef}} → {@code {code: 0|1, operatorRef, error}}</li>
 * </ul>
 * Status is uniform: {@code GET /{type}/status/{reference}} → {@code {status: SUCCESS|FAILED|PENDING|NOT_FOUND}}.
 */
@RestController
public class BillerController {

    private static final Set<String> TYPES = Set.of("electricity", "dth", "recharge");

    private final BillerEngine engine;

    public BillerController(BillerEngine engine) {
        this.engine = engine;
    }

    @PostMapping("/electricity/pay")
    public ResponseEntity<Map<String, Object>> electricity(@RequestBody Map<String, Object> body) {
        return respond(engine.pay("electricity", str(body, "clientRef"), str(body, "consumerNumber"),
                num(body, "amountPaise")), p -> map(
                "status", p.outcome().name(),
                "billerRef", p.billerTxnId(),
                "message", p.outcome() == Outcome.SUCCESS ? "Bill paid" : p.reason()));
    }

    @PostMapping("/dth/pay")
    public ResponseEntity<Map<String, Object>> dth(@RequestBody Map<String, Object> body) {
        long paise = new BigDecimal(str(body, "amount")).movePointRight(2).longValueExact();
        return respond(engine.pay("dth", str(body, "requestId"), str(body, "subscriberId"), paise), p -> map(
                "result", p.outcome() == Outcome.SUCCESS ? "OK" : "REJECTED",
                "dthTxnId", p.billerTxnId(),
                "reason", p.reason()));
    }

    @PostMapping("/recharge/pay")
    public ResponseEntity<Map<String, Object>> recharge(@RequestBody Map<String, Object> body) {
        return respond(engine.pay("recharge", str(body, "txnRef"), str(body, "mobile"), num(body, "amountPaise")),
                p -> map(
                        "code", p.outcome() == Outcome.SUCCESS ? 0 : 1,
                        "operatorRef", p.billerTxnId(),
                        "error", p.reason()));
    }

    @GetMapping("/{type}/status/{reference}")
    public ResponseEntity<Map<String, Object>> status(@PathVariable String type, @PathVariable String reference) {
        if (!TYPES.contains(type)) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(map("status", engine.status(type, reference).name()));
    }

    private ResponseEntity<Map<String, Object>> respond(BillerEngine.Decision decision,
                                                        java.util.function.Function<BillerEngine.Payment, Map<String, Object>> body) {
        if (decision instanceof Respond(BillerEngine.Payment payment, long delayMs)) {
            sleep(delayMs);
            return ResponseEntity.ok(body.apply(payment));
        }
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(map("error", "Biller system busy"));
    }

    private static void sleep(long ms) {
        if (ms <= 0) {
            return;
        }
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static String str(Map<String, Object> body, String key) {
        Object v = body.get(key);
        if (v == null || v.toString().isBlank()) {
            throw new IllegalArgumentException(key + " is required");
        }
        return v.toString();
    }

    private static long num(Map<String, Object> body, String key) {
        return Long.parseLong(str(body, key));
    }

    private static Map<String, Object> map(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1]);
        }
        return m;
    }
}
