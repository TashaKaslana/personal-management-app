package com.example.personal_management_app.note.reminder.dtos;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import lombok.Data;
import com.example.personal_management_app.note.reminder.enums.ReminderRepeat;

import java.time.OffsetDateTime;

@Data
public class SetReminderRequest {
    @NotNull
    private OffsetDateTime at;

    private ReminderRepeat repeat;

    @PositiveOrZero
    private Long version;
}
