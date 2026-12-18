package com.linkpulse.config;

import com.linkpulse.analytics.tracking.ClickMetrics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.SyncTaskExecutor;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.Executor;

/**
 * Executor for asynchronous click tracking.
 * <p>
 * With {@code linkpulse.analytics.async.enabled=true} (default) clicks are persisted on a bounded thread pool
 * ({@code core}..{@code max} threads, bounded queue). When the queue is full the task is dropped and counted
 * instead of running on the request thread or throwing into the redirect response — redirect latency is never
 * held hostage by analytics. Setting the flag to {@code false} swaps in a synchronous executor (used by tests).
 */
@Configuration
@EnableAsync
public class AsyncConfig {

    private static final Logger log = LoggerFactory.getLogger(AsyncConfig.class);

    @Bean(name = "analyticsExecutor")
    public Executor analyticsExecutor(AppProperties properties, ClickMetrics clickMetrics) {
        AppProperties.Async cfg = properties.getAnalytics().getAsync();
        if (!cfg.isEnabled()) {
            log.info("Analytics async disabled: click tracking runs on the caller thread");
            return new SyncTaskExecutor();
        }
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(cfg.getCorePoolSize());
        executor.setMaxPoolSize(cfg.getMaxPoolSize());
        executor.setQueueCapacity(cfg.getQueueCapacity());
        executor.setThreadNamePrefix("analytics-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(10);
        executor.setRejectedExecutionHandler((runnable, pool) -> {
            clickMetrics.markDropped();
            log.warn("Analytics queue saturated (capacity {}); dropping click event to protect redirect latency",
                    cfg.getQueueCapacity());
        });
        executor.initialize();
        return executor;
    }
}
