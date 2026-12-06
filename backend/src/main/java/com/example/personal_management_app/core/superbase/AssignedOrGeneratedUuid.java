package com.example.personal_management_app.core.superbase;

import org.hibernate.annotations.IdGeneratorType;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Generates a random {@link java.util.UUID} on insert when the entity identifier is {@code null},
 * while preserving a client-assigned {@link java.util.UUID} when already populated.
 */
@IdGeneratorType(AssignedOrGeneratedUuidGenerator.class)
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.FIELD, ElementType.METHOD})
public @interface AssignedOrGeneratedUuid {
}
