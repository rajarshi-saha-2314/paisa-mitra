package com.paisamitra.biller.payment;

import com.paisamitra.biller.adapter.BillerAdapter;
import com.paisamitra.biller.adapter.BillerAdapter.Paid;
import com.paisamitra.biller.adapter.BillerAdapter.Rejected;
import com.paisamitra.biller.adapter.BillerAdapter.Unknown;
import com.paisamitra.biller.adapter.BillerAdapterFactory;
import com.paisamitra.biller.adapter.BillerUnreachableException;
import com.paisamitra.biller.jms.ResultPublisher;
import com.paisamitra.biller.payment.PaymentStore.AlreadyFinal;
import com.paisamitra.biller.payment.PaymentStore.AlreadyUnknown;
import com.paisamitra.biller.payment.PaymentStore.Proceed;
import com.paisamitra.biller.payment.PaymentStore.WasInFlight;
import com.paisamitra.common.events.BillerDispatchMessage;
import com.paisamitra.common.events.BillerType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * The decision at the heart of R7/R8, with the database, JMS and HTTP mocked out: which biller failures may be
 * retried (never reached) and which must not be (outcome unknown -> poller), and that a payment is never sent twice.
 */
@ExtendWith(MockitoExtension.class)
class BillPaymentProcessorTest {

    @Mock PaymentStore store;
    @Mock BillerAdapterFactory adapters;
    @Mock ResultPublisher results;
    @Mock BillerAdapter adapter;
    @Mock BillerPayment recorded;
    @InjectMocks BillPaymentProcessor processor;

    private final UUID paymentId = UUID.randomUUID();
    private final BillerDispatchMessage message = new BillerDispatchMessage(UUID.randomUUID(), "TXN-20261129-000042",
            "BSES_DELHI", BillerType.ELECTRICITY, "1234567890", 199_900, UUID.randomUUID(), Instant.now());

    @BeforeEach
    void freshPayment() {
        when(store.begin(message)).thenReturn(new Proceed(paymentId));
        when(adapters.forType(BillerType.ELECTRICITY)).thenReturn(adapter);
    }

    @Test
    void paidIsRecordedAndPublishedOnce() {
        when(adapter.pay(any())).thenReturn(new Paid("BSES-991"));
        when(store.succeed(paymentId, "BSES-991")).thenReturn(Optional.of(recorded));

        processor.process(message);

        verify(results).publish(recorded);
        verify(store, never()).retryPending(any(), anyString());
    }

    @Test
    void aDefinitiveRejectionFailsWithoutRetrying() {
        when(adapter.pay(any())).thenReturn(new Rejected("Invalid consumer number"));
        when(store.fail(paymentId, "Invalid consumer number")).thenReturn(Optional.of(recorded));

        processor.process(message);

        verify(results).publish(recorded);
        verify(store, never()).retryPending(any(), anyString());
    }

    @Test
    void neverReachedIsRethrownSoJmsRedeliversWithBackoff() {
        when(adapter.pay(any())).thenThrow(new BillerUnreachableException("connect timeout", null));

        assertThatThrownBy(() -> processor.process(message)).isInstanceOf(BillerUnreachableException.class);

        verify(store).retryPending(eq(paymentId), anyString());
        verifyNoInteractions(results);   // nothing published: the payment is still pending, not failed
    }

    @Test
    void anAmbiguousOutcomeIsHandedToThePollerAndNeverRetried() {
        when(adapter.pay(any())).thenReturn(new Unknown("read timeout after the biller accepted"));
        when(store.markUnknown(paymentId, "read timeout after the biller accepted", false)).thenReturn(Optional.of(recorded));

        processor.process(message);   // no exception: JMS must NOT redeliver (that could pay twice)

        verify(results).publish(recorded);
        verify(store, never()).retryPending(any(), anyString());
    }
}

/** Redelivered or duplicate dispatches: the biller is never called again. */
@ExtendWith(MockitoExtension.class)
class BillPaymentProcessorDuplicateTest {

    @Mock PaymentStore store;
    @Mock BillerAdapterFactory adapters;
    @Mock ResultPublisher results;
    @InjectMocks BillPaymentProcessor processor;

    private final BillerDispatchMessage message = new BillerDispatchMessage(UUID.randomUUID(), "TXN-20261129-000043",
            "JIO_PREPAID", BillerType.RECHARGE, "9812345678", 29_900, UUID.randomUUID(), Instant.now());

    @Test
    void anAlreadyFinalPaymentIsRepublishedNotRepaid() {
        BillerPayment done = mock(BillerPayment.class);
        when(store.begin(message)).thenReturn(new AlreadyFinal(done));

        processor.process(message);

        verify(results).publish(done);
        verifyNoInteractions(adapters);
    }

    @Test
    void anUnknownPaymentBelongsToThePoller() {
        when(store.begin(message)).thenReturn(new AlreadyUnknown());

        processor.process(message);

        verifyNoInteractions(adapters, results);
    }

    @Test
    void aCrashMidCallBecomesUnknownBecauseTheBillerMayHavePaid() {
        BillerPayment interrupted = mock(BillerPayment.class);
        UUID id = UUID.randomUUID();
        when(interrupted.getId()).thenReturn(id);
        when(store.begin(message)).thenReturn(new WasInFlight(interrupted));
        when(store.markUnknown(eq(id), anyString(), anyBoolean())).thenReturn(Optional.of(interrupted));

        processor.process(message);

        verify(results).publish(interrupted);
        verifyNoInteractions(adapters);
    }
}
