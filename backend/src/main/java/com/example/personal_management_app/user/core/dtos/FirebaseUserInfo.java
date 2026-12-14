package com.example.personal_management_app.user.core.dtos;

public record FirebaseUserInfo(
    String uid,
    String email,
    boolean emailVerified,
    String name,
    String avatarUrl
) {}
