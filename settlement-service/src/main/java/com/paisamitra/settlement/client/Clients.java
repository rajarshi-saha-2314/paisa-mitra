package com.paisamitra.settlement.client;

import com.paisamitra.common.security.InternalApi;
import com.paisamitra.settlement.config.SettlementProperties;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * HTTP clients for the services the batch jobs talk to. Any failure throws, which fails the current step; the job
 * can then be restarted from that step (Spring Batch records progress in the JDBC job repository).
 */
public final class Clients {

    private Clients() {
    }

    private static RestClient client(RestClient.Builder builder, String baseUrl, String token, Duration readTimeout) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(3));
        factory.setReadTimeout(readTimeout);
        RestClient.Builder b = builder.clone().baseUrl(baseUrl).requestFactory(factory);
        if (token != null) {
            b.defaultHeader(InternalApi.TOKEN_HEADER, token);
        }
        return b.build();
    }

    public record LedgerBillPayment(String reference, String accountRef, long amountPaise, Instant initiatedAt) {
    }

    public record PostingResult(String reference, String externalRef, long amountPaise, String state, boolean replayed) {
    }

    public record CommissionPayable(UUID agentId, long balancePaise) {
    }

    @Component
    public static class LedgerClient {
        private final RestClient rest;

        public LedgerClient(RestClient.Builder builder, SettlementProperties props) {
            this.rest = client(builder, props.services().ledger(), props.internalApiToken(), Duration.ofSeconds(30));
        }

        public List<LedgerBillPayment> completedBillPayments(String billerCode, LocalDate date) {
            return rest.get().uri(u -> u.path("/internal/v1/bill-payments").queryParam("billerCode", billerCode)
                    .queryParam("date", date).build()).retrieve().body(new ParameterizedTypeReference<>() { });
        }

        public PostingResult settle(String billerCode, LocalDate date, long amountPaise) {
            return rest.post().uri("/internal/v1/settlements").contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("billerCode", billerCode, "businessDate", date.toString(), "amountPaise", amountPaise))
                    .retrieve().body(PostingResult.class);
        }

        public List<CommissionPayable> commissionPayables() {
            return rest.get().uri("/internal/v1/commission-payables").retrieve()
                    .body(new ParameterizedTypeReference<>() { });
        }

        public PostingResult payout(UUID agentId, String period, long amountPaise) {
            return rest.post().uri("/internal/v1/commission-payouts").contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("agentId", agentId, "period", period, "amountPaise", amountPaise))
                    .retrieve().body(PostingResult.class);
        }
    }

    public record Biller(String code, String name, String type, boolean active) {
    }

    @Component
    public static class BillerCatalogClient {
        private final RestClient rest;

        public BillerCatalogClient(RestClient.Builder builder, SettlementProperties props) {
            this.rest = client(builder, props.services().biller(), props.internalApiToken(), Duration.ofSeconds(10));
        }

        public List<Biller> activeBillers() {
            return rest.get().uri("/internal/v1/billers").retrieve().body(new ParameterizedTypeReference<>() { });
        }
    }

    /** Downloads a biller's end-of-day settlement file (real billers deliver these via SFTP/API; ours via HTTP). */
    @Component
    public static class BillerReportClient {
        private final RestClient rest;

        public BillerReportClient(RestClient.Builder builder, SettlementProperties props) {
            this.rest = client(builder, props.services().billerReports(), null, Duration.ofSeconds(60));
        }

        public Path downloadDaily(String billerType, LocalDate date) {
            String csv = rest.get().uri(u -> u.path("/{type}/reports/daily").queryParam("date", date)
                    .build(billerType.toLowerCase())).retrieve().body(String.class);
            try {
                Path file = Files.createTempFile("recon-" + billerType.toLowerCase() + "-" + date + "-", ".csv");
                Files.writeString(file, csv == null ? "" : csv);
                return file;
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }
}
