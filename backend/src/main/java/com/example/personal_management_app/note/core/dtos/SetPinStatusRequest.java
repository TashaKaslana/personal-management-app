package com.example.personal_management_app.note.core.dtos;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import lombok.Data;

@Data
public class SetPinStatusRequest {
    @NotNull
    private Boolean pinned;

    @PositiveOrZero
    private Long version;
}
