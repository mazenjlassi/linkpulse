package com.linkpulse.analytics.repository;

import com.linkpulse.analytics.entity.ClickEvent;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

public interface ClickEventRepository extends JpaRepository<ClickEvent, Long> {

    // ---- Breakdowns over click_events for one link within [fromInclusive, toExclusive) (UTC) ----
    // Native queries are used here because the projections aggregate on low-cardinality enum columns
    // and return the label directly as text.

    @Query(value = """
            SELECT c.device_type AS name, COUNT(*) AS clicks
            FROM click_events c
            WHERE c.short_url_id = :shortUrlId AND c.clicked_at >= :fromInclusive AND c.clicked_at < :toExclusive
            GROUP BY c.device_type
            ORDER BY clicks DESC, name ASC
            """, nativeQuery = true)
    List<NameCountProjection> countByDeviceType(@Param("shortUrlId") Long shortUrlId,
                                                @Param("fromInclusive") Instant fromInclusive,
                                                @Param("toExclusive") Instant toExclusive);

    @Query(value = """
            SELECT c.browser AS name, COUNT(*) AS clicks
            FROM click_events c
            WHERE c.short_url_id = :shortUrlId AND c.clicked_at >= :fromInclusive AND c.clicked_at < :toExclusive
            GROUP BY c.browser
            ORDER BY clicks DESC, name ASC
            """, nativeQuery = true)
    List<NameCountProjection> countByBrowser(@Param("shortUrlId") Long shortUrlId,
                                             @Param("fromInclusive") Instant fromInclusive,
                                             @Param("toExclusive") Instant toExclusive);

    @Query(value = """
            SELECT c.operating_system AS name, COUNT(*) AS clicks
            FROM click_events c
            WHERE c.short_url_id = :shortUrlId AND c.clicked_at >= :fromInclusive AND c.clicked_at < :toExclusive
            GROUP BY c.operating_system
            ORDER BY clicks DESC, name ASC
            """, nativeQuery = true)
    List<NameCountProjection> countByOperatingSystem(@Param("shortUrlId") Long shortUrlId,
                                                      @Param("fromInclusive") Instant fromInclusive,
                                                      @Param("toExclusive") Instant toExclusive);

    /** Top 10 referrer hosts; clicks without a referrer are grouped as {@code direct}. */
    @Query(value = """
            SELECT COALESCE(c.referrer, 'direct') AS name, COUNT(*) AS clicks
            FROM click_events c
            WHERE c.short_url_id = :shortUrlId AND c.clicked_at >= :fromInclusive AND c.clicked_at < :toExclusive
            GROUP BY COALESCE(c.referrer, 'direct')
            ORDER BY clicks DESC, name ASC
            LIMIT 10
            """, nativeQuery = true)
    List<NameCountProjection> countByReferrer(@Param("shortUrlId") Long shortUrlId,
                                              @Param("fromInclusive") Instant fromInclusive,
                                              @Param("toExclusive") Instant toExclusive);

    /** Clicks per UTC hour-of-day across the selected period (hours without clicks are filled in the service). */
    @Query(value = """
            SELECT CAST(EXTRACT(HOUR FROM c.clicked_at AT TIME ZONE 'UTC') AS INTEGER) AS hour, COUNT(*) AS clicks
            FROM click_events c
            WHERE c.short_url_id = :shortUrlId AND c.clicked_at >= :fromInclusive AND c.clicked_at < :toExclusive
            GROUP BY 1
            ORDER BY 1
            """, nativeQuery = true)
    List<HourCountProjection> countByHourOfDay(@Param("shortUrlId") Long shortUrlId,
                                               @Param("fromInclusive") Instant fromInclusive,
                                               @Param("toExclusive") Instant toExclusive);

    // ---- Recent raw events ----

    @Query("""
            SELECT c.clickedAt AS clickedAt, c.referrer AS referrer, c.deviceType AS deviceType,
                   c.browser AS browser, c.operatingSystem AS operatingSystem, s.shortCode AS shortCode
            FROM ClickEvent c JOIN ShortUrl s ON s.id = c.shortUrlId
            WHERE c.shortUrlId = :shortUrlId
            ORDER BY c.clickedAt DESC, c.id DESC
            """)
    List<RecentClickProjection> findRecentByShortUrlId(@Param("shortUrlId") Long shortUrlId, Pageable pageable);

    @Query("""
            SELECT c.clickedAt AS clickedAt, c.referrer AS referrer, c.deviceType AS deviceType,
                   c.browser AS browser, c.operatingSystem AS operatingSystem, s.shortCode AS shortCode
            FROM ClickEvent c JOIN ShortUrl s ON s.id = c.shortUrlId
            WHERE s.user.id = :userId
            ORDER BY c.clickedAt DESC, c.id DESC
            """)
    List<RecentClickProjection> findRecentByUserId(@Param("userId") Long userId, Pageable pageable);
}
