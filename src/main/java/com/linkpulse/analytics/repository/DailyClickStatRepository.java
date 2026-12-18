package com.linkpulse.analytics.repository;

import com.linkpulse.analytics.entity.DailyClickStat;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;

public interface DailyClickStatRepository extends JpaRepository<DailyClickStat, Long> {

    /**
     * Atomic counter increment. Concurrent workers incrementing the same (link, day) row are serialised by
     * PostgreSQL's row lock and never lose an update, unlike a read-modify-write cycle in application code.
     */
    @Modifying
    @Query(value = """
            INSERT INTO daily_click_stats (short_url_id, day, clicks)
            VALUES (:shortUrlId, :day, 1)
            ON CONFLICT (short_url_id, day)
            DO UPDATE SET clicks = daily_click_stats.clicks + 1
            """, nativeQuery = true)
    int upsertClick(@Param("shortUrlId") Long shortUrlId, @Param("day") LocalDate day);

    List<DailyClickStat> findByShortUrlIdAndDayBetweenOrderByDayAsc(Long shortUrlId, LocalDate fromDay, LocalDate toDay);

    @Query("""
            SELECT d.day AS day, SUM(d.clicks) AS clicks
            FROM DailyClickStat d
            WHERE d.shortUrlId IN (SELECT s.id FROM ShortUrl s WHERE s.user.id = :userId)
              AND d.day BETWEEN :fromDay AND :toDay
            GROUP BY d.day
            ORDER BY d.day
            """)
    List<DayCountProjection> sumDailyClicksForUser(@Param("userId") Long userId,
                                                    @Param("fromDay") LocalDate fromDay,
                                                    @Param("toDay") LocalDate toDay);

    @Query("""
            SELECT s.id AS id, s.shortCode AS shortCode, s.originalUrl AS originalUrl, SUM(d.clicks) AS clicks
            FROM DailyClickStat d JOIN ShortUrl s ON s.id = d.shortUrlId
            WHERE s.user.id = :userId AND d.day BETWEEN :fromDay AND :toDay
            GROUP BY s.id, s.shortCode, s.originalUrl
            ORDER BY SUM(d.clicks) DESC, s.id ASC
            """)
    List<TopLinkProjection> findTopLinksForUser(@Param("userId") Long userId,
                                                @Param("fromDay") LocalDate fromDay,
                                                @Param("toDay") LocalDate toDay,
                                                Pageable pageable);

    @Query("SELECT COALESCE(SUM(d.clicks), 0) FROM DailyClickStat d WHERE d.day = :day")
    long sumClicksByDay(@Param("day") LocalDate day);
}
