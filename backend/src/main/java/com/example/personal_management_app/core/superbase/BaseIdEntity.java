package com.example.personal_management_app.core.superbase;

import jakarta.persistence.Column;
import jakarta.persistence.Id;
import jakarta.persistence.MappedSuperclass;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

import java.util.UUID;

@Getter
@Setter
@MappedSuperclass
public abstract class BaseIdEntity {
    @Id
    @AssignedOrGeneratedUuid
    @NotNull
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;
}
