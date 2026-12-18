package com.linkpulse.redirect;

import com.linkpulse.support.AbstractIntegrationTest;
import com.linkpulse.support.HttpResult;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the cache-stampede protection: concurrent cache misses for the same short code must result in exactly
 * one PostgreSQL lookup, with the other requests waiting for the winner to publish the cache entry.
 */
class StampedeIntegrationTest extends AbstractIntegrationTest {

    private static final int CONCURRENCY = 24;

    @Autowired
    private RedirectCacheStats stats;

    @Test
    void concurrentCacheMissesForTheSameCodeTriggerExactlyOneDatabaseLoad() throws Exception {
        AuthSession session = registerAndLogin("stampede@example.com");
        CreatedLink link = createLinkOk(session, "https://example.com/hot-link");
        String code = link.shortCode();

        long dbLoadsBefore = stats.dbLoadsTotal();
        long waitsBefore = stats.stampedeWaitsTotal();
        long fallbacksBefore = stats.stampedeFallbacksTotal();

        ExecutorService pool = Executors.newFixedThreadPool(CONCURRENCY);
        CountDownLatch ready = new CountDownLatch(CONCURRENCY);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<HttpResult>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < CONCURRENCY; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await(5, TimeUnit.SECONDS);
                    return click(code, CHROME_DESKTOP_UA, null);
                }));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            for (Future<HttpResult> future : futures) {
                HttpResult result = future.get(20, TimeUnit.SECONDS);
                assertThat(result.status()).isEqualTo(302);
                assertThat(result.header("Location")).isEqualTo("https://example.com/hot-link");
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(stats.dbLoadsTotal() - dbLoadsBefore)
                .as("only the lock holder should query PostgreSQL")
                .isEqualTo(1);
        assertThat(stats.stampedeWaitsTotal() - waitsBefore)
                .as("other requests should wait for the cache to be populated")
                .isGreaterThanOrEqualTo(1);
        assertThat(stats.stampedeFallbacksTotal() - fallbacksBefore)
                .as("no waiter should have needed the database fallback")
                .isZero();
        assertThat(redisTemplate.opsForValue().get(urlCacheKey(code))).contains("https://example.com/hot-link");
        assertThat(redisTemplate.hasKey("lock:url:" + code)).as("lock must be released").isFalse();
    }
}
