package com.linkpulse.analytics.dto;

import java.time.LocalDate;

public record DailyClicks(LocalDate date, long clicks) {
}
