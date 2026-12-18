package com.linkpulse.redirect;

import com.linkpulse.analytics.tracking.ClickRecordedEvent;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.time.Instant;

/**
 * Public redirection endpoint. Kept as thin as possible: resolve the link (Redis first, PostgreSQL on miss),
 * publish a click event for asynchronous processing, and answer with 302 Found.
 * <p>
 * The {@code Cache-Control: no-store} header stops browsers/CDNs from caching the redirect themselves, so every
 * visit is counted and link updates/expiry take effect immediately. (If pure throughput mattered more than
 * analytics accuracy, a short {@code max-age} would offload redirects to clients/CDNs at the cost of undercounting.)
 */
@RestController
@Tag(name = "Redirect", description = "Short-link resolution and redirection")
public class RedirectController {

    private final RedirectService redirectService;
    private final ApplicationEventPublisher eventPublisher;

    public RedirectController(RedirectService redirectService, ApplicationEventPublisher eventPublisher) {
        this.redirectService = redirectService;
        this.eventPublisher = eventPublisher;
    }

    @GetMapping("/{shortCode:[A-Za-z0-9_-]{3,32}}")
    @Operation(summary = "Resolve a short code and redirect (302)",
            description = "Returns 302 with a Location header. 404 for unknown codes, 410 for disabled or expired links.")
    public ResponseEntity<Void> redirect(@PathVariable String shortCode, HttpServletRequest request) {
        RedirectService.ResolvedLink link = redirectService.resolve(shortCode);

        // Hand off analytics: with the default async executor this returns immediately and the click is persisted
        // on a background thread; the redirect response never waits for PostgreSQL analytics writes.
        eventPublisher.publishEvent(new ClickRecordedEvent(
                link.id(),
                Instant.now(),
                request.getHeader(HttpHeaders.REFERER),
                request.getHeader(HttpHeaders.USER_AGENT)
        ));

        return ResponseEntity.status(HttpStatus.FOUND)
                .location(URI.create(link.originalUrl()))
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .build();
    }
}
