package com.linkpulse.url.repository;

import com.linkpulse.analytics.repository.TopLinkProjection;
import com.linkpulse.url.entity.ShortUrl;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ShortUrlRepository extends JpaRepository<ShortUrl, Long> {

    Optional<ShortUrl> findByShortCode(String shortCode);

    boolean existsByShortCode(String shortCode);

    Optional<ShortUrl> findByIdAndUserId(Long id, Long userId);

    Page<ShortUrl> findByUserId(Long userId, Pageable pageable);

    Page<ShortUrl> findByUserIdAndActive(Long userId, boolean active, Pageable pageable);

    /**
     * Atomic SQL increment ({@code SET total_clicks = total_clicks + 1}) — safe under concurrent clicks,
     * unlike a read-modify-write through the persistence context.
     */
    @Modifying
    @Query("update ShortUrl s set s.totalClicks = s.totalClicks + 1 where s.id = :id")
    int incrementTotalClicks(@Param("id") Long id);

    @Query("select coalesce(sum(s.totalClicks), 0) from ShortUrl s where s.user.id = :userId")
    long sumTotalClicksByUserId(@Param("userId") Long userId);

    @Query("select coalesce(sum(s.totalClicks), 0) from ShortUrl s")
    long sumTotalClicks();

    /** All-time most popular links (admin statistics). */
    @Query("""
            SELECT s.id AS id, s.shortCode AS shortCode, s.originalUrl AS originalUrl, s.totalClicks AS clicks
            FROM ShortUrl s
            WHERE s.totalClicks > 0
            ORDER BY s.totalClicks DESC, s.id ASC
            """)
    List<TopLinkProjection> findTopLinksAllTime(Pageable pageable);

    long countByUserId(Long userId);

    long countByUserIdAndActiveTrue(Long userId);

    long countByActiveTrue();

    /** Admin listing: fetch owners in the same query to avoid N+1 selects. */
    @Query(value = "select s from ShortUrl s join fetch s.user",
            countQuery = "select count(s) from ShortUrl s")
    Page<ShortUrl> findAllWithUser(Pageable pageable);

    @Query("select s from ShortUrl s join fetch s.user where s.id = :id")
    Optional<ShortUrl> findWithUserById(@Param("id") Long id);
}
