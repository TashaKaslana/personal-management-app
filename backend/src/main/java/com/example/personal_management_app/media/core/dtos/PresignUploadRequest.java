package com.example.personal_management_app.media.core.dtos;

import com.example.personal_management_app.media.core.enums.MediaScope;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.util.UUID;

public record PresignUploadRequest(
        UUID id,
        @NotNull MediaScope scope,
        UUID noteId,
        @NotBlank String mimeType,
        @NotNull @Positive Long sizeBytes
) {
}
