package com.linkpulse.url.controller;

import com.linkpulse.common.dto.PageResponse;
import com.linkpulse.url.dto.CreateUrlRequest;
import com.linkpulse.url.dto.ShortUrlResponse;
import com.linkpulse.url.dto.UpdateUrlRequest;
import com.linkpulse.url.service.UrlService;
import com.linkpulse.user.UserPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/urls")
@Tag(name = "URLs", description = "Create and manage short links")
@SecurityRequirement(name = "bearerAuth")
public class UrlController {

    private final UrlService urlService;

    public UrlController(UrlService urlService) {
        this.urlService = urlService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create a short link",
            description = "Generates a random Base62 code unless customAlias is supplied. Rate limited per user (token bucket in Redis).")
    public ShortUrlResponse create(@AuthenticationPrincipal UserPrincipal principal,
                                   @Valid @RequestBody CreateUrlRequest request) {
        return urlService.createUrl(principal.getId(), request);
    }

    @GetMapping
    @Operation(summary = "List the authenticated user's links (paginated, newest first)")
    public PageResponse<ShortUrlResponse> list(@AuthenticationPrincipal UserPrincipal principal,
                                               @RequestParam(defaultValue = "0") int page,
                                               @RequestParam(defaultValue = "20") int size,
                                               @Parameter(description = "Optional active/disabled filter")
                                               @RequestParam(required = false) Boolean active) {
        return urlService.listUrls(principal.getId(), page, size, active);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get one of the authenticated user's links")
    public ShortUrlResponse get(@AuthenticationPrincipal UserPrincipal principal, @PathVariable Long id) {
        return urlService.getUrl(principal.getId(), id);
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update a link's destination, title, expiry and enabled flag",
            description = "Evicts the redirect cache entry and bumps the analytics cache version after commit.")
    public ShortUrlResponse update(@AuthenticationPrincipal UserPrincipal principal,
                                   @PathVariable Long id,
                                   @Valid @RequestBody UpdateUrlRequest request) {
        return urlService.updateUrl(principal.getId(), id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Delete a link and all of its analytics data",
            description = "Evicts the redirect cache entry and bumps the analytics cache version after commit.")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal UserPrincipal principal, @PathVariable Long id) {
        urlService.deleteUrl(principal.getId(), id);
        return ResponseEntity.noContent().build();
    }
}
