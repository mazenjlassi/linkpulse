package com.linkpulse.admin.dto;

import jakarta.validation.constraints.NotNull;

public record UpdateLinkStatusRequest(
        @NotNull Boolean active
) {
}
