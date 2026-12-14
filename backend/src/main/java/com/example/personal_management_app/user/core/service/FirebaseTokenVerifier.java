package com.example.personal_management_app.user.core.service;

import com.example.personal_management_app.user.core.dtos.FirebaseUserInfo;

public interface FirebaseTokenVerifier {
    FirebaseUserInfo verify(String idToken);
}
