package com.linkpulse.analytics.tracking;

import com.linkpulse.analytics.entity.Browser;
import com.linkpulse.analytics.entity.ClickEvent;
import com.linkpulse.analytics.entity.DeviceType;
import com.linkpulse.analytics.entity.OperatingSystem;
import com.linkpulse.analytics.repository.ClickEventRepository;
import com.linkpulse.analytics.repository.DailyClickStatRepository;
import com.linkpulse.url.repository.ShortUrlRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class ClickTrackingServiceTest {

    @Mock
    private ClickEventRepository clickEventRepository;
    @Mock
    private DailyClickStatRepository dailyClickStatRepository;
    @Mock
    private ShortUrlRepository shortUrlRepository;

    private ClickTrackingService service;

    @BeforeEach
    void setUp() {
        service = new ClickTrackingService(clickEventRepository, dailyClickStatRepository,
                shortUrlRepository, new UserAgentParser());
    }

    @Test
    void recordClickPersistsParsedEventUpsertsDailyStatAndIncrementsCounter() {
        // 2026-12-18T23:30:00Z must roll up into the UTC day 2026-12-18 even in non-UTC server zones.
        Instant clickedAt = Instant.parse("2026-12-18T23:30:00Z");
        service.recordClick(new ClickRecordedEvent(42L, clickedAt,
                "https://www.GitHub.com/org/repo?secret=1",
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36"));

        ArgumentCaptor<ClickEvent> captor = ArgumentCaptor.forClass(ClickEvent.class);
        verify(clickEventRepository).save(captor.capture());
        ClickEvent saved = captor.getValue();
        assertThat(saved.getShortUrlId()).isEqualTo(42L);
        assertThat(saved.getClickedAt()).isEqualTo(clickedAt);
        assertThat(saved.getReferrer()).isEqualTo("github.com");
        assertThat(saved.getDeviceType()).isEqualTo(DeviceType.DESKTOP);
        assertThat(saved.getBrowser()).isEqualTo(Browser.CHROME);
        assertThat(saved.getOperatingSystem()).isEqualTo(OperatingSystem.WINDOWS);

        verify(dailyClickStatRepository).upsertClick(42L, LocalDate.of(2026, 12, 18));
        verify(shortUrlRepository).incrementTotalClicks(42L);
    }

    @Test
    void recordClickWithoutReferrerOrUserAgentStoresNullsAndOtherEnums() {
        Instant clickedAt = Instant.parse("2026-12-18T01:00:00Z");
        service.recordClick(new ClickRecordedEvent(7L, clickedAt, null, null));

        ArgumentCaptor<ClickEvent> captor = ArgumentCaptor.forClass(ClickEvent.class);
        verify(clickEventRepository).save(captor.capture());
        ClickEvent saved = captor.getValue();
        assertThat(saved.getReferrer()).isNull();
        assertThat(saved.getDeviceType()).isEqualTo(DeviceType.OTHER);
        assertThat(saved.getBrowser()).isEqualTo(Browser.OTHER);
        assertThat(saved.getOperatingSystem()).isEqualTo(OperatingSystem.OTHER);
        verify(dailyClickStatRepository).upsertClick(7L, LocalDate.of(2026, 12, 18));
    }
}
