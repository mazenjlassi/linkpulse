package com.linkpulse.analytics.tracking;

import com.linkpulse.analytics.entity.ClickEvent;
import com.linkpulse.analytics.repository.ClickEventRepository;
import com.linkpulse.analytics.repository.DailyClickStatRepository;
import com.linkpulse.url.repository.ShortUrlRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.ZoneOffset;

/**
 * Persists one click in a single database transaction:
 * <ol>
 *   <li>insert the raw event into {@code click_events};</li>
 *   <li>atomically upsert the per-day rollup in {@code daily_click_stats};</li>
 *   <li>atomically increment the denormalised all-time counter on {@code short_urls}.</li>
 * </ol>
 */
@Service
public class ClickTrackingService {

    private final ClickEventRepository clickEventRepository;
    private final DailyClickStatRepository dailyClickStatRepository;
    private final ShortUrlRepository shortUrlRepository;
    private final UserAgentParser userAgentParser;

    public ClickTrackingService(ClickEventRepository clickEventRepository,
                                DailyClickStatRepository dailyClickStatRepository,
                                ShortUrlRepository shortUrlRepository,
                                UserAgentParser userAgentParser) {
        this.clickEventRepository = clickEventRepository;
        this.dailyClickStatRepository = dailyClickStatRepository;
        this.shortUrlRepository = shortUrlRepository;
        this.userAgentParser = userAgentParser;
    }

    @Transactional
    public void recordClick(ClickRecordedEvent event) {
        UserAgentInfo info = userAgentParser.parse(event.userAgent());
        String referrer = ReferrerNormalizer.normalize(event.referrer());

        // save() with IDENTITY generation issues the INSERT immediately, so a concurrently deleted link
        // surfaces here as a foreign-key violation (caught by the listener).
        clickEventRepository.save(new ClickEvent(
                event.shortUrlId(),
                event.clickedAt(),
                referrer,
                info.deviceType(),
                info.browser(),
                info.operatingSystem()
        ));

        LocalDate day = LocalDate.ofInstant(event.clickedAt(), ZoneOffset.UTC);
        dailyClickStatRepository.upsertClick(event.shortUrlId(), day);
        shortUrlRepository.incrementTotalClicks(event.shortUrlId());
    }
}
