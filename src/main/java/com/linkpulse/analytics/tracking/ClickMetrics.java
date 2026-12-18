package com.linkpulse.analytics.tracking;

import io.micrometer.core.instrument.FunctionCounter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.LongAdder;

/**
 * Counters for the asynchronous click pipeline: recorded, dropped (executor queue saturated) and failed
 * (e.g. the link was deleted before the event was processed).
 */
@Component
public class ClickMetrics {

    private final LongAdder recorded = new LongAdder();
    private final LongAdder dropped = new LongAdder();
    private final LongAdder failed = new LongAdder();

    public ClickMetrics(MeterRegistry registry) {
        FunctionCounter.builder("linkpulse.clicks.recorded", this, ClickMetrics::recordedTotal)
                .description("Click events persisted to PostgreSQL").register(registry);
        FunctionCounter.builder("linkpulse.clicks.dropped", this, ClickMetrics::droppedTotal)
                .description("Click events dropped because the async queue was full").register(registry);
        FunctionCounter.builder("linkpulse.clicks.failed", this, ClickMetrics::failedTotal)
                .description("Click events that could not be processed").register(registry);
    }

    public void markRecorded() {
        recorded.increment();
    }

    public void markDropped() {
        dropped.increment();
    }

    public void markFailed() {
        failed.increment();
    }

    public long recordedTotal() {
        return recorded.sum();
    }

    public long droppedTotal() {
        return dropped.sum();
    }

    public long failedTotal() {
        return failed.sum();
    }
}
