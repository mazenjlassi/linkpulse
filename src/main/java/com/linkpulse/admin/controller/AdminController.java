package com.linkpulse.admin.controller;

import com.linkpulse.admin.dto.AdminStatsResponse;
import com.linkpulse.admin.dto.AdminUrlResponse;
import com.linkpulse.admin.dto.AdminUserResponse;
import com.linkpulse.admin.dto.UpdateLinkStatusRequest;
import com.linkpulse.admin.dto.UpdateUserStatusRequest;
import com.linkpulse.admin.service.AdminService;
import com.linkpulse.common.dto.PageResponse;
import com.linkpulse.user.UserPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin")
@Tag(name = "Administration", description = "User/link moderation and system statistics (ADMIN role required)")
@SecurityRequirement(name = "bearerAuth")
public class AdminController {

    private final AdminService adminService;

    public AdminController(AdminService adminService) {
        this.adminService = adminService;
    }

    @GetMapping("/users")
    @Operation(summary = "List registered users (paginated)")
    public PageResponse<AdminUserResponse> listUsers(@RequestParam(defaultValue = "0") int page,
                                                     @RequestParam(defaultValue = "20") int size) {
        return adminService.listUsers(page, size);
    }

    @PatchMapping("/users/{id}/status")
    @Operation(summary = "Enable or disable a user account",
            description = "Disabling blocks API access immediately and revokes all refresh tokens of that user.")
    public AdminUserResponse setUserStatus(@AuthenticationPrincipal UserPrincipal principal,
                                           @PathVariable Long id,
                                           @Valid @RequestBody UpdateUserStatusRequest request) {
        return adminService.setUserEnabled(principal.getId(), id, request.enabled());
    }

    @GetMapping("/urls")
    @Operation(summary = "List all short links with their owners (paginated)")
    public PageResponse<AdminUrlResponse> listUrls(@RequestParam(defaultValue = "0") int page,
                                                   @RequestParam(defaultValue = "20") int size) {
        return adminService.listUrls(page, size);
    }

    @PatchMapping("/urls/{id}/status")
    @Operation(summary = "Enable or disable any short link (e.g. to block abusive links)",
            description = "Evicts the redirect cache entry after commit, so the new state applies immediately.")
    public AdminUrlResponse setLinkStatus(@AuthenticationPrincipal UserPrincipal principal,
                                          @PathVariable Long id,
                                          @Valid @RequestBody UpdateLinkStatusRequest request) {
        return adminService.setLinkActive(principal.getId(), id, request.active());
    }

    @GetMapping("/stats")
    @Operation(summary = "System statistics: database totals, cache effectiveness, click pipeline and Redis info")
    public AdminStatsResponse stats() {
        return adminService.getStats();
    }
}
