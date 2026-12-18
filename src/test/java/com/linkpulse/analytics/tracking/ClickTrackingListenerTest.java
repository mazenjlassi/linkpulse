package com.linkpulse.analytics.tracking;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class ClickTrackingListenerTest {

    @Test
    void listenerSwallowsFailuresSoRedirectsAreNeverAffected() {
        ClickTrackingService service = mock(ClickTrackingService.class);
        ClickMetrics metrics = new ClickMetrics(new io.micrometer.core.instrument.simple.SimpleMeterRegistry());
        ClickTrackingListener listener = new ClickTrackingListener(service, metrics);

        ClickRecordedEvent event = new ClickRecordedEvent(1L, Instant.now(), null, null);
        doThrow(new IllegalStateException("db down")).when(service).recordClick(event);

        assertThatCode(() -> listener.handle(event)).doesNotThrowAnyException();
        assertThat(metrics.failedTotal()).isEqualTo(1);
        assertThat(metrics.recordedTotal()).isZero();
    }

    @Test
    void listenerCountsSuccessfulRecordings() {
        ClickTrackingService service = mock(ClickTrackingService.class);
        ClickMetrics metrics = new ClickMetrics(new io.micrometer.core.instrument.simple.SimpleMeterRegistry());
        ClickTrackingListener listener = new ClickTrackingListener(service, metrics);

        ClickRecordedEvent event = new ClickRecordedEvent(1L, Instant.now(), null, null);
        listener.handle(event);

        verify(service).recordClick(event);
        assertThat(metrics.recordedTotal()).isEqualTo(1);
        assertThat(metrics.failedTotal()).isZero();
    }
}
