package com.example.personal_management_app.media.core.dtos;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

public record BatchPresignDownloadRequest(
        @NotEmpty @Size(max = 50) List<@NotNull UUID> mediaIds
) {
}
